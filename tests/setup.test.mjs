import test from 'node:test';
import assert from 'node:assert/strict';
import {join,resolve} from 'node:path';
import * as fs from 'node:fs';
import {tmpdir} from 'node:os';
import {createServer} from 'node:net';
import {randomUUID} from 'node:crypto';
import {spawn} from 'node:child_process';
import {once} from 'node:events';
import {choose,discover,codexConfig,claudeConfig,probe} from '../setup.mjs';

function sandbox(t) {
  const p=fs.mkdtempSync(join(tmpdir(),'agent setup '));
  t.after(()=>fs.rmSync(p,{force:true,recursive:true}));
  return p;
}

test('select one installed pack and stop on ties or incompatible versions',t=>{
  const root=sandbox(t);
  for (const [name,version] of [['Wrong version','26.2'],['Rocky Peak','26.4.1']]) {
    const p=join(root,name);
    fs.mkdirSync(join(p,'mods'),{recursive:true});
    fs.writeFileSync(join(p,'minecraftinstance.json'),JSON.stringify({gameVersion:version,baseModLoader:{name:'fabric-0.20.1-'+version}}));
  }
  const packs=discover([root]);
  const pack=choose(packs);
  assert.equal(pack.name,'Rocky Peak');
  assert.equal(choose([pack, {...pack,name:'Other'}]),null);
  const installed={...pack,installed:['mod.jar']};
  assert.equal(choose([pack,installed]),installed);
  assert.equal(choose([installed,{...installed,name:'Other'}]),null);
  fs.writeFileSync(join(root,'Rocky Peak','mods','ai-agent-connection.jar'),'wrong jar');
  assert.match(choose(discover([root])).issue,/Different/);
  fs.writeFileSync(join(root,'Rocky Peak','mods','ai-agent-connection-2.jar'),'duplicate');
  assert.match(choose(discover([root])).issue,/Duplicate/);
});

test('Codex updates launch keys once, preserving other settings and line endings',()=>{
  const other='[mcp_servers.other]\r\ncommand = "unchanged"\r\n';
  const old='model = "example"\r\n[mcp_servers.minecraft-builder]\r\ncommand = "old" # keep\r\nargs = ["old"]\r\nstartup_timeout_sec = 90\r\n'+other;
  const run=text=>codexConfig(text,"C:\\Node Folder\\node.exe",["D:\\Tom's pack\\bridge.mjs","D:\\Test"]);
  const out=run(old);
  assert.ok(out.endsWith(other));
  assert.ok(out.includes(' # keep\r\n'));
  assert.ok(out.includes('startup_timeout_sec = 90'));
  assert.equal(run(out),out);
  assert.equal(run(run('')),run(''));
  assert.throws(()=>run(old.replace('["old"]','[\r\n "old"\r\n]')));
  assert.throws(()=>run(old.replace('command = "old"','enabled = false')));
});

test('Claude Code and Desktop retain client and server preferences on repeat setup',()=>{
  for (const code of [true,false]) {
    const original={settings:{mode:1},mcpServers:{extra:{command:'other'},'minecraft-builder':{command:'old',env:{KEEP:'yes'}}}};
    const run=text=>claudeConfig(text,'node',['bridge','pack'],code);
    const out=run(JSON.stringify(original));
    const cfg=JSON.parse(out);
    assert.equal(run(out),out);
    assert.deepEqual(cfg.settings,original.settings);
    assert.deepEqual(cfg.mcpServers.extra,original.mcpServers.extra);
    assert.equal(cfg.mcpServers['minecraft-builder'].env.KEEP,'yes');
    assert.equal(cfg.mcpServers['minecraft-builder'].type,code?'stdio':undefined);
    assert.throws(()=>run('{malformed'));
  }
});

test('offline probe needs no world and does not claim live success',t=>{
  const dir=sandbox(t);
  assert.match(probe(resolve('companion/bridge.mjs'),dir,false),/not tested/);
  assert.throws(()=>probe(resolve('companion/bridge.mjs'),dir,true),/where failed/);
});

test('live verification via the actual bridge requests only where then camera',async t=>{
  const dir=sandbox(t), key=randomUUID(), calls=[];
  const server=createServer(socket=>{
    let data=Buffer.alloc(0);
    socket.on('data',chunk=>{
      data=Buffer.concat([data,chunk]);
      if (data.length<4 || data.length<4+data.readUInt32BE()) return;
      const msg=JSON.parse(data.subarray(4));
      assert.equal(msg.key,key);
      calls.push(msg.action);
      if (msg.action==='where') socket.end(JSON.stringify({session:'demo',feet:[1,2,3]}));
      else {
        assert.equal(msg.session,'demo');
        socket.end(JSON.stringify({png:'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVQIW2P4//8/AwAI/AL+KDvqeAAAAABJRU5ErkJggg=='}));
      }
    });
  });
  server.listen(0,'127.0.0.1');
  await once(server,'listening');
  t.after(()=>server.close());
  fs.writeFileSync(join(dir,'.agent-connection.json'),JSON.stringify({port:server.address().port,key}));
  const child=spawn(process.execPath,['--input-type=module','-e',
    "import {probe} from './setup.mjs'; probe('companion/bridge.mjs',process.argv[1],true)",dir],{stdio:'inherit'});
  assert.equal((await once(child,'exit'))[0],0);
  assert.deepEqual(calls,['where','camera']);
  assert.deepEqual(fs.readdirSync(dir),['.agent-connection.json']);
});
