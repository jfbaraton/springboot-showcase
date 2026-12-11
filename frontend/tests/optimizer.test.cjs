const {test}=require('node:test');
const assert=require('node:assert/strict');
const ts=require('typescript'), fs=require('node:fs'), vm=require('node:vm');
const source=ts.transpileModule(fs.readFileSync('src/optimizer.ts','utf8'),{compilerOptions:{module:ts.ModuleKind.CommonJS,target:ts.ScriptTarget.ES2022,experimentalDecorators:true}}).outputText;
function harness(handler) {
 const timers=new Map();let sequence=0;
 const location=new URL('http://localhost/?page=optimizer');
 const context={exports:{},URL,URLSearchParams,AbortController,location,
  history:{replaceState:(_,__,url)=>location.href=String(url)},
  setTimeout:fn=>{timers.set(++sequence,fn);return sequence;},clearTimeout:id=>timers.delete(id),
  fetch:async(url,options)=>({ok:true,json:async()=>handler(url,options)}),
  require:name=>name==='@angular/core'?{Component:()=>value=>value,Input:()=>()=>{}}:{}};
 vm.runInNewContext(source,context);
 const app=new context.exports.Optimizer({detectChanges(){}});app.csrf='test-csrf';
 return {app,timers,location};
}
function status(id,state='STARTED'){return {executionId:id,status:state,exitCode:state,progress:[{phase:'REPLAYING',ticker:'AAPL',completed:10000,total:75360}],history:[]};}
const summaries=[{ticker:'*',positive_combinations:61},{ticker:'AAPL',positive_combinations:2},{ticker:'NVDA',positive_combinations:0}];
test('loads empty runs without starting a job',async()=>{
 let calls=0;const {app}=harness((url,options)=>{calls++;assert.equal(options.method,'GET');return [];});
 await app.ngOnInit();assert.equal(calls,1);assert.equal(app.selectedId,null);assert.equal(app.loadingRuns,false);
});
test('starts with CSRF, polls, loads completed results, and paginates ticker scopes',async()=>{
 let complete=false,posts=0;
 const {app,timers,location}=harness((url,options)=>{
  if(options.method==='POST'){posts++;assert.equal(options.headers['X-CSRF-TOKEN'],'test-csrf');return {executionId:7,status:'STARTING'};}
  if(url.endsWith('/7'))return status(7,complete?'COMPLETED':'STARTED');
  if(url.endsWith('/tickers'))return summaries;
  if(url.includes('/results')){const q=new URL(url,'http://localhost').searchParams;const total=summaries.find(s=>s.ticker===q.get('ticker')).positive_combinations;return Array.from({length:Math.min(50,Math.max(0,total-Number(q.get('offset'))))},()=>({}));}
  return [];
 });
 await app.start();assert.equal(posts,1);assert.equal(location.searchParams.get('run'),'7');assert.equal(app.percent,13);assert.equal(timers.size,1);
 await app.start();assert.equal(posts,1);
 complete=true;await app.retry();assert.equal(timers.size,0);assert.equal(app.percent,100);assert.equal(app.results.length,50);assert.equal(app.total,61);
 await app.page(1);assert.equal(app.offset,50);assert.equal(app.results.length,11);
 await app.selectTicker('AAPL');assert.equal(app.offset,0);assert.equal(app.results.length,2);
 await app.selectTicker('NVDA');assert.equal(app.total,0);assert.equal(app.results.length,0);app.ngOnDestroy();
});
test('ignores stale responses when another run is selected',async()=>{
 let resolveFirst;
 const {app,timers}=harness(url=>url.endsWith('/1')?new Promise(resolve=>resolveFirst=resolve):status(2,'FAILED'));
 const first=app.selectRun(1);await app.selectRun(2);resolveFirst(status(1));await first;
 assert.equal(app.selectedId,2);assert.equal(app.status.status,'FAILED');assert.equal(app.polling,false);assert.equal(timers.size,0);
});
test('retains progress through network failure and supports retry and cleanup',async()=>{
 let fail=false;const {app,timers}=harness(()=>{if(fail)throw new Error('Network disconnected');return status(1);});
 await app.selectRun(1);fail=true;await app.retry();assert.match(app.error,/Network disconnected/);assert.equal(app.progress.completed,10000);assert.equal(timers.size,0);
 fail=false;await app.retry();assert.equal(app.error,'');assert.equal(timers.size,1);app.ngOnDestroy();assert.equal(timers.size,0);
});
test('failed jobs never load summaries or continue polling',async()=>{
 const {app,timers}=harness(url=>{assert.ok(!url.endsWith('/tickers'));return status(1,'FAILED');});
 await app.selectRun(1);assert.equal(app.status.status,'FAILED');assert.equal(app.results.length,0);assert.equal(timers.size,0);
});

test('multi-ticker comparison sends filters and server-side ordering and resets pagination',async()=>{
 let query;
 const {app}=harness(url=>{query=new URL(url,'http://localhost').searchParams;return [{ticker:'AAPL',matching_tickers:2,result_count:8}];});
 app.selectedId=7;app.summaries=summaries;
 await app.toggleTicker('AAPL');await app.toggleTicker('NVDA');
 assert.equal(query.getAll('ticker').join(','),'AAPL,NVDA');
 app.offset=50;app.sort='sales';app.direction='asc';app.sharedOnly=true;
 await app.changeOrder();
 assert.equal(app.offset,0);assert.equal(query.get('sort'),'sales');assert.equal(query.get('direction'),'asc');assert.equal(query.get('sharedOnly'),'true');assert.equal(app.total,8);
 app.sort='gain_percent';await app.changeOrder();assert.equal(query.get('sort'),'gain_percent');
 await app.toggleTicker('NVDA');assert.equal(app.sharedOnly,false);assert.equal(query.getAll('ticker').join(','),'AAPL');
 await app.toggleTicker('*');assert.equal(query.getAll('ticker').join(','),'*');
});
