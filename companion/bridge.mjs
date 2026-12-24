import net from 'node:net';
import {readFileSync,writeFileSync} from 'node:fs';
import {createInterface} from 'node:readline';
import {join} from 'node:path';
const dir=process.argv[2]; if(!dir) throw Error('Pass the Minecraft instance folder as the first argument.');
const point={type:'array',items:{type:'integer'},minItems:3,maxItems:3};
const vec={...point,items:{type:'number'}};
const box={from:point,to:point,block:{type:'string'}};
const rate={type:'integer',minimum:1,maximum:1024,default:32};
function tool(name,description,properties={},required=[]){
 return {name,description,inputSchema:{type:'object',properties,required,additionalProperties:false}};
}
import {randomUUID} from 'node:crypto';
const agentId=randomUUID();
const taskId={type:'string',pattern:'^[a-zA-Z0-9_-]{1,80}$',description:'Optional unique task handle. Use the same handle across stages and build batches.'};
const tools=[
 tool('task','For a Minecraft building request, call this FIRST immediately on receipt, before surveying or planning. Supply label and Surveying. Returns player location like where. Update phase during work. After checking the final build call Done. Use separate IDs for simultaneous plans. Cancelled clears only the plan, not queued edits.',{label:{type:'string',maxLength:60},phase:{type:'string',enum:['Surveying','Designing','Preparing','Checking','Refining','Waiting','Done','Cancelled']},id:taskId},['phase']),
 tool('where','Get feet, aimed block up to 64 blocks away, face, dimension, build progress and undo depth. For build requests call task first.'),
 tool('scan','Read up to 4096 blocks (distant terrain may take a retry) in inclusive box. All coordinates are absolute Minecraft [x,y,z].',{from:point,to:point},['from','to']),
 tool('build','Use a short label for the task list. Up to five waiting jobs are processed in order. Queue ordered inclusive boxes (omit to for single blocks), up to 32768 placements within the world border. Distant chunks load temporarily. Use only vanilla minecraft: blocks. For smoke place a lit campfire. For tall smoke use minecraft:campfire[lit=true,signal_fire=true] on a hay block. Empty campfires can be placed but cannot be removed by agent undo. Use minecraft:oak_stairs[facing=east] etc. Set replace true for removal with minecraft:air or overwrites. Rate is placements per tick. Poll where until complete.',{id:taskId,boxes:{type:'array',items:{type:'object',properties:box,required:['from','block'],additionalProperties:false},minItems:1,maxItems:4096},label:{type:'string',description:'Short name for the in-game preview',maxLength:36},rate,replace:{type:'boolean',default:false}},['boxes']),
 tool('cancel','Stop the current edit and discard all waiting builds. Cancelling undo leaves partial restoration.'),
 tool('undo','Revert last build in this dimension if blocks still match. Excludes side effects.',{rate}),
 tool('camera','Take a Minecraft PNG from eye looking at look, both absolute XYZ. Stay within client-loaded terrain. Omit both for player screen including HUD.',{eye:vec,look:vec})
];
let session;
async function call(action,args={}){
 if(!tools.some(t=>t.name===action))throw Error('Unknown tool');
 if(action!=='where'&&action!=='task'&&!session)throw Error('Call where first');
 const {key,port}=JSON.parse(readFileSync(join(dir,'.agent-connection.json'),'utf8'));
 const data=Buffer.from(JSON.stringify({id:agentId,...args,action,session,key}));
 if(data.length>1000000)throw Error('Split into smaller batches');
 const header=Buffer.alloc(4);header.writeUInt32BE(data.length);
 const raw=await new Promise((ok,fail)=>{
  const s=net.createConnection({host:'127.0.0.1',port},()=>s.write(Buffer.concat([header,data])));
  const chunks=[];
  s.setTimeout(13000,()=>s.destroy(Error('Game timed out')));
  s.on('error',fail).on('data',chunk=>chunks.push(chunk)).on('end',()=>ok(Buffer.concat(chunks).toString()));
 });
 const result=JSON.parse(raw);
 if(result.error)throw Error(result.error);
 if(action==='where'||action==='task')session=result.session;
 return result;
}
const content=text=>({content:[{type:'text',text}]});
async function dispatch({method,params}){
 switch(method){
 case 'initialize':return {instructions:'For each requested build immediately call task with the build name and Surveying before any other work. Report stages with task. Keep its ID for build calls. End the plan with Done after final checks.',protocolVersion:['2024-11-05','2025-03-26','2025-06-18','2025-11-25'].includes(params.protocolVersion)?params.protocolVersion:'2025-06-18',capabilities:{tools:{}},serverInfo:{name:'minecraft-builder',version:'0.5.4'}};
 case 'ping':return {};
 case 'tools/list':return {tools};
 case 'tools/call':try{
  const r=await call(params.name,params.arguments);
  return r.png?{content:[{type:'image',mimeType:'image/png',data:r.png}]}:content(JSON.stringify(r));
 }catch(e){return {...content(e.message+' | Check that AI Agent is running in private singleplayer and unpaused.'),isError:true};}
 default:throw Error('Method not found');
 }
}
if(process.argv[3]){
 const w=await call('where');console.log(w);
 for(const a of JSON.parse(process.argv[3])){
  const r=await call(a.action,a);
  if(r.png)writeFileSync(a.file,Buffer.from(r.png,'base64'));else console.log(r);
 }
}else{
 for await(const line of createInterface({input:process.stdin})){
  let msg;
  try{
   msg=JSON.parse(line);
   if(msg.id===undefined)continue;
   console.log(JSON.stringify({jsonrpc:'2.0',id:msg.id,result:await dispatch(msg)}));
  }catch(e){console.log(JSON.stringify({jsonrpc:'2.0',id:msg?.id??null,error:{code:msg?-32601:-32700,message:e.message}}));}
 }
}





