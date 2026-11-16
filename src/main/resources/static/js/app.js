import {get,raw} from './api.js';
import {execute,replay,pending,isBusy,observed} from './commands.js';
import {el,button,link,text,errors,errorMessage} from './view.js';
import {clearDraft,remember,readDraft,writeDraft} from './drafts.js';
import * as entrepreneur from './entrepreneur.js';
import * as manager from './manager.js';
const main=document.getElementById('main'),noticeBox=document.getElementById('notice'),recovery=document.getElementById('recovery');
let mode=null,product=null,generation=0,mutating=false;
function notice(message,success=false){noticeBox.replaceChildren(el('div',{class:success?'success':'info'},message));}
function showError(error,form){if(form)errors(form,error);noticeBox.replaceChildren(el('div',{class:'error-box',role:'alert'},errorMessage(error)));}
function env(){const turn=generation;return{mode,product,current:()=>turn===generation,notice:(...args)=>{if(turn===generation)notice(...args);},error:(...args)=>{if(turn===generation)showError(...args);},command,action,refresh:()=>render(),canonical:hash=>{if(turn===generation&&location.hash!==hash)history.replaceState(null,'',hash);}};}
function roleLinks(){
  const role=location.hash.startsWith('#/manager')?'manager':'entrepreneur';
  const saved=readDraft('navigation.roles'),routes={};
  if(saved&&typeof saved==='object'&&!Array.isArray(saved))for(const name of ['entrepreneur','manager']){
    const route=saved[name],prefix='#/'+name;
    if(typeof route==='string'&&(route===prefix||route.startsWith(prefix+'/')||route.startsWith(prefix+'?')))routes[name]=route;
  }
  routes[role]=location.hash || '#/entrepreneur';writeDraft('navigation.roles',routes);
  for(const name of ['entrepreneur','manager'])document.getElementById(name+'-role').href=routes[name] || '#/'+name;
}
async function render(navigation=false){
  const turn=++generation,hash=location.hash || '#/entrepreneur';
  const [path,search='']=hash.slice(2).split('?'),parts=path.split('/'),query=new URLSearchParams(search);
  document.querySelectorAll('nav a').forEach(a=>a.toggleAttribute('aria-current',false));
  document.getElementById(parts[0]==='manager'?'manager-role':'entrepreneur-role').setAttribute('aria-current','page');
  main.setAttribute('aria-busy','true');
  main.replaceChildren(el('p',{class:'loading',role:'status'},'Загружаем сохранённые данные…'));
  try{
    const content=parts[0]==='manager'?(parts.length===3?await manager.details(env(),parts[1],parts[2],query):await manager.list(env(),query)):(parts[1]?await entrepreneur.application(env(),parts[1],query):await entrepreneur.home(env()));
    if(turn===generation){main.replaceChildren(content);main.removeAttribute('aria-busy');if(navigation){main.focus({preventScroll:true});window.scrollTo(0,0);}const fact=query.get('fact');if(['monthlyRevenue','operatingExpenses','existingObligationPayments','repaymentSource'].includes(fact))main.querySelector('[data-edit-fact="'+fact+'"]')?.click();}
  }catch(error){if(turn===generation){main.replaceChildren(el('h1',{},'Данные недоступны'),el('div',{class:'error-box'},errorMessage(error)),button('Повторить чтение',()=>render()),link('К началу','#/entrepreneur'));main.removeAttribute('aria-busy');}}
  try{if(turn===generation)roleLinks();}catch{/* Optional navigation preferences must not block the view. */}
  finally{recoveryView();}
}
async function config(){
  mode=null;
  try{const c=await get('/api/ui/config');if(!['DEMO','REAL'].includes(c.aiMode))throw new Error('Неизвестный режим сервера.');mode=c.aiMode;document.getElementById('mode').textContent=mode;document.getElementById('mode-description').textContent=mode==='DEMO'?'Учебный режим. Используются подготовленные ответы. Рассмотрение менеджером тоже демонстрационное':'Ответы через OpenAI API, расходуется бюджет приложения';}
  catch(error){document.getElementById('mode').textContent='Режим неизвестен';document.getElementById('mode-description').replaceChildren(text('Не удалось определить режим. AI-действия недоступны.'),button('Загрузить режим',async()=>{await config();await render();},{class:'secondary'}));}
  try{product=await get('/api/loan-product');}catch{notice('Условия продукта не загрузились. Обновите страницу перед анализом.');}
}
async function command(spec,form){
  return action(form,send=>send(spec));
}
async function action(form,work){
  if(mutating)return;
  const turn=generation;
  let hash=location.hash,changed=false;
  mutating=true;
  const buttons=[...form.querySelectorAll('button')].map(b=>[b,b.disabled]);buttons.forEach(([b])=>b.disabled=true);
  try{await work(async spec=>{
    if(turn!==generation||location.hash!==hash)throw new Error('Предыдущий шаг сохранён. Продолжите из выбранной заявки явно.');
    if(spec.context.ai&&!mode)throw new Error('Сначала загрузите режим сервера.');
    notice(spec.context.label+'…');
    spec.context={...spec.context,...(spec.context.draft?{draftSnapshot:spec.context.draftSnapshot ?? JSON.stringify(readDraft(spec.context.draft))}:{})};
    const result=await execute(spec);
    if(spec.context.kind==='manager')completeManagerDraft(result);
    if(spec.context.kind==='create')try{remember(result.data.id);}catch{/* Server ID remains in the command Location. */}
    if(turn!==generation||location.hash!==hash)return Promise.reject(new Error('Команда завершена в прежнем контексте.'));
    await completed(result,hash,true);hash=location.hash;changed=true;
    if(result.status===202)throw new Error('Обработка выполняется. Проверьте сохранённое состояние; продолжение доступно после завершения.');
    return result;
  });}
  catch(error){if(turn===generation){showError(error,form);if(['CONFIRMATION_SUPERSEDED','DATA_VERSION_CONFLICT','REVIEW_STATE_CONFLICT','DIALOG_STATE_CONFLICT','ANALYSIS_ALREADY_COMPLETED'].includes(error.body?.code))changed=true;}}
  finally{if(changed&&turn===generation&&location.hash===hash)await render();mutating=false;buttons.forEach(([b,disabled])=>b.disabled=disabled);recoveryView();}
}
function completeManagerDraft(result){
  const c=result.context;
  if(c.kind==='manager'&&result.status!==202&&typeof c.draftSnapshot==='string'){
    manager.completedDraft(c.draft,c.draftSnapshot,result.key);
    clearDraft(c.draft,c.draftSnapshot);
  }
}
async function completed(result,startedHash,defer=false,startedTurn=generation){
  completeManagerDraft(result);
  const c=result.context;
  if(c.kind==='create')try{remember(result.data.id);}catch{/* URL also retains ID */}
  if(location.hash!==startedHash||startedTurn!==generation)return;
  const cleared=result.status!==202&&c.draft&&typeof c.draftSnapshot==='string'&&clearDraft(c.draft,c.draftSnapshot);
  if(c.kind==='edit'&&cleared)clearDraft('editing.'+c.app,JSON.stringify({version:c.editingVersion}));
  let destination=location.hash;
  if(c.kind==='create')destination=entrepreneur.route(result.data.id);
  if(c.kind==='attempt')destination=entrepreneur.route(c.app,result.data.attemptId);
  if(c.kind==='analysis')destination=entrepreneur.route(c.app,c.attempt,result.data.operationId);
  if(c.kind==='confirm'||c.kind==='correction')destination=entrepreneur.route(c.app,c.attempt,null,result.data.confirmationId);
  const noChange=c.kind==='edit'&&raw(result.data.dataVersion)===String(c.baseVersion);
  if(c.kind==='edit'&&!noChange)destination=entrepreneur.route(c.app, null,null,null,'application');
  const message=result.status===202?'Обработка продолжается. Можно проверить готовность результата.':noChange?'Изменений нет: версия осталась прежней.':c.kind==='correction'?'Обновлённые сведения подтверждены. Получите новый предварительный результат':c.kind==='confirm'?'Сведения подтверждены':c.kind==='answer'?'Ответ сохранён':null;
  if(message)notice(message,result.status!==202);else noticeBox.replaceChildren();
  if(defer){history.replaceState(null,'',destination);return;}
  if(location.hash!==destination)location.hash=destination;else await render();
  if(result.status===202)poll(result.key,startedHash,generation);
}
function recoveryView(){
  recovery.replaceChildren();let list;
  try{list=pending();}catch(error){showError(error);return;}
  if(!list.length)return;
  recovery.append(el('h2',{},'Сохранённые запросы для проверки и повтора'));
  for(const c of list){
    const row=el('section',{class:'card'},el('h3',{},c.context.label),text('Результат ещё не определён. Повтор отправляет тот же ключ и точное тело.'),el('details',{},el('summary',{},'Сведения запроса'),el('p',{class:'id'},c.method+' '+c.url+' · ключ '+c.key)));
    if(c.context.app)row.append(link('Открыть контекст',c.context.kind==='manager'?'#/manager/'+c.context.app+'/'+c.context.report:entrepreneur.route(c.context.app,c.context.attempt,c.context.kind==='analysis'?c.operationId:null)));
    row.append(button('Повторить сохранённый запрос',async()=>{
      if(mutating)return;if(c.context.ai&&!mode){showError(new Error('Сначала загрузите режим сервера.'));return;}
      const hash=location.hash,turn=generation;mutating=true;recoveryView();try{await completed(await replay(c.key),hash,false,turn);}catch(error){if(turn===generation)showError(error);}finally{mutating=false;recoveryView();}
    },{class:'secondary','data-replay':c.key,disabled:mutating||isBusy(c.key)||(c.context.ai&&!mode)}));
    if(c.location)row.append(button('Проверить состояние',()=>check(c),{class:'secondary'}));recovery.append(row);
  }
}
async function check(c){
  const hash=location.hash,turn=generation;
  try{const data=await get(c.location);observed(c.key,data);if(location.hash===hash&&turn===generation){notice('Прочитано сохранённое состояние. GET не запускает AI или восстановление операции.');await render();}}catch(error){if(turn===generation)showError(error);}recoveryView();
}
async function poll(key,hash,turn){
  for(let i=0;i<8;i++){
    await new Promise(resolve=>setTimeout(resolve,1000));
    if(location.hash!==hash||turn!==generation)return;
    const c=pending().find(c=>c.key===key);if(!c?.location)return;
    try{const data=await get(c.location);if(observed(key,data)){if(location.hash===hash&&turn===generation)await render();recoveryView();return;}}catch{return;}
  }
  if(location.hash===hash&&turn===generation)notice('Ожидание остановлено. Операция могла продолжиться на сервере. Проверьте состояние или повторите сохранённый запрос.');recoveryView();
}
document.querySelector('.skip').addEventListener('click',e=>{e.preventDefault();main.focus();main.scrollIntoView();});
window.addEventListener('hashchange',()=>{noticeBox.replaceChildren();render(true);});
await config();await render(true);
