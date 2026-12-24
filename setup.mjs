/** Agent-run setup. Only the selected pack and user-level client are configured. */
import * as fs from 'node:fs';
import { join, resolve, dirname, basename } from 'node:path';
import { homedir } from 'node:os';
import { createHash, randomUUID } from 'node:crypto';
import { spawnSync } from 'node:child_process';
import { parseArgs } from 'node:util';
import { fileURLToPath } from 'node:url';
import { inflateRawSync } from 'node:zlib';

const repo = 'https://github.com/Bin2hellnbak/AI-Agent-Connection';
const mod = {
  file: 'ai-agent-connection-0.5.4.jar',
  hash: '0fbce56fa2c66836fba089a45fcdc6a960b1610c81cdb581ab6d95ea8a49ace0',
  url: repo + '/releases/download/v0.5.4/ai-agent-connection-0.5.4.jar'
};
const api = {
  file: 'fabric-api-0.170.1+26.4.1.jar',
  hash: 'f12968c58ba86ada3840f3cab59db7e695974498b7aa85f7b8c759201a1f977b',
  url: 'https://maven.fabricmc.net/net/fabricmc/fabric-api/fabric-api/0.170.1+26.4.1/fabric-api-0.170.1+26.4.1.jar'
};
const bridgeHash = 'd55036cc854f807ac322a2a6441f9a23f08b125a059d74b5511bbbc836995451';
// 0.5.3 with and without its bundled bridge. Never overwrite unknown builds.
const previous = new Set([
  '5bb228f664ae592433ea9061d2bf5cdf05c1c0ed5e8c9e406f480ddb911cb35e',
  'e032e892125900a704d3b2013254650d3492374a8377a10363b8d68132190e94'
]);
const server = 'minecraft-builder';
const sha = data => createHash('sha256').update(data).digest('hex');
const fail = reason => { throw new Error(reason); };
const exists = fs.existsSync;
const read = p => fs.readFileSync(p, 'utf8');
const json = p => JSON.parse(read(p).replace(/^\uFEFF/, ''));
const children = p => {
  try { return fs.readdirSync(p, {withFileTypes:true}); }
  catch (e) { if (['ENOENT','EACCES','ENOTDIR','EPERM'].includes(e.code)) return []; throw e; }
};
const home = homedir();
const dataDir = process.env.APPDATA || (process.platform === 'darwin'
  ? join(home,'Library','Application Support') : join(home,'.config'));
const appDir = join(home,'.ai-agent-connection');
const bridge = join(appDir,'bridge-0.5.4.mjs');

// Read only the top-level Fabric metadata, even if a launcher renames a mod.
// No JAR code runs and no archive paths are extracted to disk.
function metadata(file) {
  const fd=fs.openSync(file,'r');
  try {
    const size=fs.fstatSync(fd).size;
    function part(offset,length) {
      if (offset<0 || offset+length>size || length>8*1024*1024) throw Error('Unsupported ZIP size');
      const b=Buffer.alloc(length);
      if (fs.readSync(fd,b,0,length,offset)!==length) throw Error('Incomplete ZIP');
      return b;
    }
    const tail=part(Math.max(0,size-65557),Math.min(size,65557));
    const end=tail.lastIndexOf(Buffer.from('504b0506','hex'));
    if (end<0) return {};
    const dir=part(tail.readUInt32LE(end+16),tail.readUInt32LE(end+12));
    for (let i=0;i+46<=dir.length;) {
      if (dir.readUInt32LE(i)!==0x02014b50) return {};
      const n=dir.readUInt16LE(i+28);
      if (dir.toString('utf8',i+46,i+46+n)==='fabric.mod.json') {
        const offset=dir.readUInt32LE(i+42), header=part(offset,30);
        const compressed=dir.readUInt32LE(i+20), method=dir.readUInt16LE(i+10);
        if (compressed>1024*1024 || ![0,8].includes(method)) return {};
        const data=part(offset+30+header.readUInt16LE(26)+header.readUInt16LE(28),compressed);
        const raw=method===8?inflateRawSync(data,{maxOutputLength:1024*1024}):data;
        return JSON.parse(raw.toString('utf8').replace(/^\uFEFF/,'')) || {};
      }
      i+=46+n+dir.readUInt16LE(i+30)+dir.readUInt16LE(i+32);
    }
  } catch { /* Older or non-Fabric JAR. Fall back to conventional filenames. */ }
  finally { fs.closeSync(fd); }
  return {};
}

export function inspect(path) {
  path = fs.realpathSync(path);
  const manifest = join(path,'minecraftinstance.json');
  const pack = exists(manifest) ? json(manifest) : {};
  const loader = pack.baseModLoader?.name || '';
  const game = pack.gameVersion || pack.baseModLoader?.minecraftVersion || '';
  const mods = join(path,'mods');
  const files = exists(mods) ? fs.readdirSync(mods) : [];
  const jars = files.filter(f=>/\.jar$/i.test(f));
  const installed=[], fabric=[];
  let badApi=false;
  for (const f of jars) {
    const info=metadata(join(mods,f));
    if (info.id==='ai_agent_connection' || /^ai[-_ ]?agent[-_ ]?connection.*\.jar$/i.test(f)) installed.push(f);
    if (info.id==='fabric-api' || (!info.id && /^fabric[-_]api(?:[-_].*)?\.jar$/i.test(f))) {
      fabric.push(f);
      const version=String(info.version).split('+')[1];
      if (!info.id || (version && /^\d+\.\d+/.test(version) && !/^26\.4(?:\.|$)/.test(version))) badApi=true;
    }
  }
  let issue = '';
  const digest=installed.length===1 ? sha(fs.readFileSync(join(mods,installed[0]))) : null;
  const v = /^fabric-(\d+)\.(\d+)\.(\d+)(?:-|$)/i.exec(loader);
  if (game && game !== '26.4.1') issue = 'Requires Minecraft 26.4.1';
  else if (loader && (!v || (+v[1] === 0 && (+v[2] < 20 || (+v[2] === 20 && +v[3] < 1)))))
    issue = 'Requires Fabric Loader 0.20.1 or newer';
  else if (files.some(f=>/^(ai[-_ ]?agent[-_ ]?connection|fabric-api).*\.jar\.(disabled|off)$/i.test(f)))
    issue = 'A required mod is disabled. Check launcher settings first.';
  else if (installed.length > 1 || fabric.length > 1) issue = 'Duplicate mod or Fabric API JARs. Resolve before continuing.';
  else if (badApi) issue = 'Check Fabric API compatibility for Minecraft 26.4.1.';
  else if (installed.length && digest!==mod.hash && !previous.has(digest))
    issue = 'Different mod version or build. Check the latest setup guide before replacing it.';
  return {path, name:pack.name || basename(path), game, loader, installed, fabric, issue, upgrade:previous.has(digest)};
}

export function discover(roots, singles=[]) {
  const paths = new Set(singles);
  for (const root of roots) {
    for (const e of children(root)) {
      if (!e.isDirectory()) continue;
      const p = join(root,e.name);
      paths.add(p);
      paths.add(join(p,'.minecraft'));
      paths.add(join(p,'minecraft'));
    }
  }
  const result = new Map();
  for (const p of paths) {
    if (!exists(join(p,'minecraftinstance.json')) && !exists(join(p,'mods'))) continue;
    try {
      const key=process.platform==='win32'?fs.realpathSync(p).toLowerCase():fs.realpathSync(p);
      if (result.has(key)) continue;
      result.set(key,inspect(p));
    } catch { result.set(p,{path:p, installed:[], issue:'Could not read instance metadata'}); }
  }
  return [...result.values()];
}

export function choose(packs) {
  const installed = packs.filter(p=>p.installed.length);
  if (installed.length) return installed.length === 1 ? installed[0] : null;
  const compatible = packs.filter(p=>p.game && p.loader && !p.issue);
  return compatible.length === 1 ? compatible[0] : null;
}

function locations(root) {
  if (root) return discover([resolve(root)]);
  const bases = [home,join(home,'Games'),join(home,'Documents'),dataDir,
    process.env.LOCALAPPDATA,join(home,'.local','share')].filter(Boolean);
  const roots = bases.flatMap(p=>['CurseForge/Minecraft/Instances','curseforge/minecraft/Instances',
    'Curse/Minecraft/Instances','PrismLauncher/instances','ModrinthApp/profiles','com.modrinth.theseus/profiles',
    'MultiMC/instances'].map(d=>join(p,d)));
  return discover(new Set(roots),[join(dataDir,'.minecraft'),join(dataDir,'minecraft'),join(home,'.minecraft')]);
}

// Only edit conventional, single-line launch keys. Leave advanced syntax for the agent.
export function codexConfig(old, command, args) {
  const nl = old.includes('\r\n') ? '\r\n' : '\n';
  const header = '[mcp_servers.minecraft-builder]';
  const lines = old.split(nl);
  const sections = lines.flatMap((l,i)=>/^\s*\[mcp_servers\.minecraft-builder\]\s*(?:#.*)?$/.test(l) ? [i] : []);
  const keys = {command:JSON.stringify(command),args:JSON.stringify(args)};
  if (/"""|'''/.test(old) || sections.length>1) fail('Complex TOML. Merge the minecraft-builder entry with a TOML-aware tool.');
  if (!sections.length) {
    if (/minecraft-builder|^\s*mcp_servers\s*=/m.test(old)) fail('Nonstandard MCP config. Merge the server using the client tools.');
    return old + (old && !old.endsWith('\n') ? nl : '') + [header,'command = '+keys.command,'args = '+keys.args,''].join(nl);
  }
  const start=sections[0];
  const matched = new Set();
  for (let i=start+1;i<lines.length && !/^\s*\[/.test(lines[i]);i++) {
    if (/^\s*(?:url\s*=|enabled\s*=\s*false|["'](?:command|args|url|enabled)["']\s*=)/.test(lines[i])) fail('Complex, remote or disabled server. Preserve its settings.');
    const key=/^\s*(command|args)\s*=/.exec(lines[i])?.[1];
    if (!key) continue;
    const match=/^(\s*\w+\s*=\s*)(\[[^\r\n]*\]|"(?:\\.|[^"\\])*"|'[^']*')(\s*(?:#.*)?)$/.exec(lines[i]);
    if (!match || matched.has(key)) fail('Complex MCP settings. Use the client tools to merge the launch keys.');
    lines[i]=match[1]+keys[key]+match[3];
    matched.add(key);
  }
  if (!matched.has('command')) fail('Unrecognized minecraft-builder server. No config changed.');
  if (!matched.has('args')) lines.splice(start+1,0,'args = '+keys.args);
  return lines.join(nl);
}

export function claudeConfig(old, command, args, code) {
  const cfg = JSON.parse(old.replace(/^\uFEFF/,'') || '{}', (key,value)=>{
    if (Number.isInteger(value) && !Number.isSafeInteger(value)) fail('Unsafe JSON number. Use the native client tools.');
    return value;
  });
  const object = v => v && typeof v==='object' && !Array.isArray(v);
  if (!object(cfg)) fail('Invalid Claude settings.');
  cfg.mcpServers ??= {};
  if (!object(cfg.mcpServers)) fail('Invalid Claude MCP section.');
  const existing = cfg.mcpServers[server] ?? {};
  if (!object(existing) || existing.url || (existing.type && existing.type!=='stdio') || existing.disabled)
    fail('Existing server is remote or disabled. No config changed.');
  if (existing.command === command && JSON.stringify(existing.args)===JSON.stringify(args)) return old;
  cfg.mcpServers[server] = {...existing,...(code?{type:'stdio'}:{}),command,args};
  return JSON.stringify(cfg,null,2)+'\n';
}

function configPath(client) {
  switch(client) {
    case 'codex': return join(process.env.CODEX_HOME || join(home,'.codex'),'config.toml');
    case 'claude-code': {
      const custom=process.env.CLAUDE_CONFIG_DIR;
      const legacy=join(custom || join(home,'.claude'),'.claude.json');
      return custom || exists(legacy) ? legacy : join(home,'.claude.json');
    }
    case 'claude-desktop': return join(dataDir,'Claude','claude_desktop_config.json');
    default: fail('Pass --client codex, claude-code or claude-desktop for the client being configured.');
  }
}

function writeConfig(file,old,next) {
  if (old===next) return false;
  fs.mkdirSync(dirname(file),{recursive:true,mode:0o700});
  const temp=file+'.new-'+randomUUID();
  try {
    fs.writeFileSync(temp,next,{flag:'wx',mode:0o600});
    if (exists(file)) {
      if (fs.lstatSync(file).isSymbolicLink() || read(file)!==old) fail('Config changed or is a symlink. Recheck it.');
      const backup=file+'.pre-minecraft-'+randomUUID()+'.bak';
      fs.writeFileSync(backup,old,{flag:'wx',mode:0o600});
      console.log('Saved a private backup alongside the previous configuration.');
    } else if (old) fail('Config changed during setup.');
    fs.renameSync(temp,file);
    return true;
  } finally { fs.rmSync(temp,{force:true}); }
}

async function download(spec) {
  const res=await fetch(spec.url,{signal:AbortSignal.timeout(60000)});
  if (!res.ok) fail('Download failed for '+spec.file+' (HTTP '+res.status+').');
  const bytes=Buffer.from(await res.arrayBuffer());
  if (sha(bytes)!==spec.hash) fail('Checksum mismatch for '+spec.file+'. No installation performed.');
  return bytes;
}

function installFile(file,bytes) {
  fs.mkdirSync(dirname(file),{recursive:true});
  if (exists(file)) {
    if (sha(fs.readFileSync(file))!==sha(bytes)) fail('Different file already exists: '+file);
    return;
  }
  const tmp=file+'.part-'+randomUUID();
  try {
    fs.writeFileSync(tmp,bytes,{flag:'wx'});
    fs.copyFileSync(tmp,file,fs.constants.COPYFILE_EXCL);
  } finally { fs.rmSync(tmp,{force:true}); }
}

export function upgradeJar(pack,bytes) {
  const file=join(pack.path,'mods',pack.installed[0]);
  const old=fs.readFileSync(file);
  if (fs.lstatSync(file).isSymbolicLink() || !previous.has(sha(old)) || sha(bytes)!==mod.hash)
    fail('Unexpected JAR. Upgrade stopped without replacing it.');
  const backup=join(pack.path,'ai-agent-backups',randomUUID()+'-0.5.3.jar.bak');
  installFile(backup,old);
  const target=join(pack.path,'mods',mod.file);
  if (exists(target) && fs.realpathSync(target)!==fs.realpathSync(file)) fail('New mod already exists. Check for duplicates.');
  const tmp=file+'.new-'+randomUUID();
  try {
    fs.writeFileSync(tmp,bytes,{flag:'wx'});
    if (sha(fs.readFileSync(file))!==sha(old)) fail('Mod changed during setup.');
    fs.renameSync(tmp,file);
    if (file!==target && !exists(target)) fs.renameSync(file,target);
  } finally { fs.rmSync(tmp,{force:true}); }
  console.log('Updated to 0.5.4. Previous JAR backed up outside mods in ai-agent-backups.');
}

export function probe(script,instance,live) {
  const messages=[
    {id:1,method:'initialize',params:{protocolVersion:'2025-06-18',capabilities:{},clientInfo:{name:'setup',version:'1'}}},
    {method:'notifications/initialized'},
    {id:2,method:'tools/list'}
  ];
  if (live) for (const name of ['where','camera']) messages.push({id:messages.length,method:'tools/call',params:{name,arguments:{}}});
  const child=spawnSync(process.execPath,[script,instance],{
    input:messages.map(m=>JSON.stringify({jsonrpc:'2.0',...m})).join('\n')+'\n',
    encoding:'utf8',maxBuffer:96*1024*1024,timeout:40000,windowsHide:true
  });
  if (child.status!==0) fail('Bridge did not start. Check Node and the companion folder.');
  const rows=child.stdout.trim().split(/\r?\n/).map(line=>JSON.parse(line));
  const result=id=>rows.find(r=>r.id===id)?.result;
  const names=result(2)?.tools?.map(t=>t.name) || [];
  if (result(1)?.serverInfo?.name!==server || !['where','camera','task','build','undo','scan','cancel'].every(n=>names.includes(n)))
    fail('Bridge tool discovery failed.');
  if (!live) return 'Bridge ready. Live world not tested.';
  if (result(3)?.isError || !JSON.parse(result(3)?.content?.[0]?.text || '{}').feet)
    fail('where failed. Confirm the chosen pack is in private singleplayer, unpaused, with the mod loaded.');
  const image=result(4)?.content?.[0];
  if (image?.mimeType!=='image/png' || !image.data?.startsWith('iVBORw0KGgo')) fail('camera failed. Keep Minecraft rendering and retry.');
  return 'Live where and camera checks passed. No image saved or blocks edited.';
}

async function main() {
  const {values:o}=parseArgs({options:{
    root:{type:'string'},instance:{type:'string'},client:{type:'string'},list:{type:'boolean'},
    verify:{type:'boolean'},check:{type:'boolean'},update:{type:'boolean'}
  }});
  if (Number(process.versions.node.split('.')[0])<22) fail('Use Node.js 22 or newer.');
  const packs=o.instance?[inspect(resolve(o.instance))]:locations(o.root);
  if (o.list) { console.log(JSON.stringify(packs,null,2)); return; }
  const pack=o.instance?packs[0]:choose(packs);
  if (!pack) {
    console.log(JSON.stringify(packs,null,2));
    fail('No unique target. Find the correct Fabric 26.4.1 pack and pass --instance with its full path.');
  }
  if (pack.issue) fail(pack.issue);
  const instance=pack.path;
  if (!exists(join(instance,'minecraftinstance.json')) && !exists(join(instance,'mods')))
    fail('Expected a Minecraft instance folder containing mods.');
  if ((!pack.installed.length || !pack.fabric.length) && (!pack.loader || !pack.game))
    fail('Cannot confirm the version and loader. Check the launcher profile before installing missing JARs.');
  const config=configPath(o.client);
  if (!o.check && /[/\\](WindowsApps|Codex[^/\\]*|Claude[^/\\]*|\.nvm|\.fnm)[/\\]/i.test(process.execPath))
    fail('Use a stable, standalone Node executable. On Windows use setup.cmd.');
  const old=exists(config)?read(config):'';
  const args=[bridge,instance];
  const next=o.client==='codex'?codexConfig(old,process.execPath,args):claudeConfig(old,process.execPath,args,o.client==='claude-code');
  const missing=[...(!pack.installed.length || pack.upgrade?[mod]:[]),...(!pack.fabric.length?[api]:[])];
  const source=fileURLToPath(new URL('./companion/bridge.mjs',import.meta.url));
  const bytes=fs.readFileSync(source);
  if (sha(bytes)!==bridgeHash) fail('Bridge checksum mismatch. Download a fresh copy of the repository.');
  console.log('Instance:',instance,'| Client:',o.client);
  console.log('Files to install:',missing.map(x=>x.file).join(', ')||'none','| Config:',old===next?'current':'update needed');
  if (pack.upgrade && !o.update) fail('0.5.3 detected. Close this instance, then repeat with --update to back up and upgrade it.');
  if (o.check) return;
  if (o.verify) {
    if (missing.length || old!==next || !exists(bridge) || sha(fs.readFileSync(bridge))!==bridgeHash)
      fail('Setup is not current. Run setup for this client and instance before verification.');
    console.log(probe(bridge,instance,true));
    return;
  }
  const downloads=await Promise.all(missing.map(download));
  fs.mkdirSync(appDir,{recursive:true,mode:0o700});
  installFile(bridge,bytes);
  console.log(probe(bridge,instance,false));
  for (const [i,spec] of missing.entries()) {
    if (spec===mod && pack.upgrade) upgradeJar(pack,downloads[i]);
    else installFile(join(instance,'mods',spec.file),downloads[i]);
  }
  const changed=writeConfig(config,old,next);
  if (changed) console.log('Reload the AI client to discover the new tools.');
  if (missing.length) console.log('Launch the updated Minecraft instance before testing.');
  console.log('Join an unpaused private world, then test where and camera through your agent.');
}

if (process.argv[1] && resolve(process.argv[1])===fileURLToPath(import.meta.url))
  main().catch(e=>{console.error('Setup stopped:',e.message);process.exitCode=1;});
