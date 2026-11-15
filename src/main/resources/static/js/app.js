import {get,raw} from './api.js';
import {execute,replay,pending,isBusy,observed} from './commands.js';
import {el,button,link,text,errors,errorMessage} from './view.js';
import {clearDraft,remember} from './drafts.js';
import * as entrepreneur from './entrepreneur.js';
import * as manager from './manager.js';
const main=document.getElementById('main'),noticeBox=document.getElementById('notice'),recovery=document.getElementById('recovery');
let mode=null,product=null,generation=0,mutating=false;
function notice(message,success=false){noticeBox.replaceChildren(el('div',{class:success?'success':'info'},message));}
function showError(error,form){if(form)errors(form,error);noticeBox.replaceChildren(el('div',{class:'error-box',role:'alert'},errorMessage(error)));}
function env(){const turn=generation;return{mode,product,notice:(...args)=>{if(turn===generation)notice(...args);},error:showError,command,refresh:()=>render(),canonical:hash=>{if(turn===generation&&location.hash!==hash)history.replaceState(null,'',hash);}};}
async function render(navigation=false){
  const turn=++generation,hash=location.hash || '#/entrepreneur';
  const [path,search='']=hash.slice(2).split('?'),parts=path.split('/'),query=new URLSearchParams(search);
  document.querySelectorAll('nav a').forEach(a=>a.toggleAttribute('aria-current',false));
  document.getElementById(parts[0]==='manager'?'manager-role':'entrepreneur-role').setAttribute('aria-current','page');
  main.setAttribute('aria-busy','true');
  main.replaceChildren(el('p',{class:'loading',role:'status'},'Загружаем сохранённые данные…'));
  try{
    const content=parts[0]==='manager'?(parts.length===3?await manager.details(env(),parts[1],parts[2]):await manager.list(env(),query)):(parts[1]?await entrepreneur.application(env(),parts[1],query):await entrepreneur.home(env()));
    if(turn===generation){main.replaceChildren(content);main.removeAttribute('aria-busy');if(navigation){main.focus({preventScroll:true});window.scrollTo(0,0);}}
  }catch(error){if(turn===generation){main.replaceChildren(el('h1',{},'Данные недоступны'),el('div',{class:'error-box'},errorMessage(error)),button('Повторить чтение',()=>render()),link('К началу','#/entrepreneur'));main.removeAttribute('aria-busy');}}
  recoveryView();
}
async function config(){
  mode=null;
  try{const c=await get('/api/ui/config');if(!['DEMO','REAL'].includes(c.aiMode))throw new Error('Неизвестный режим сервера.');mode=c.aiMode;document.getElementById('mode').textContent=mode;document.getElementById('mode-description').textContent=mode==='DEMO'?'Подготовленные ответы, без обращения к OpenAI':'Ответы через OpenAI API, расходуется бюджет приложения';}
  catch(error){document.getElementById('mode').textContent='Режим неизвестен';document.getElementById('mode-description').replaceChildren(text('Не удалось определить режим. AI-действия недоступны.'),button('Загрузить режим',async()=>{await config();await render();},{class:'secondary'}));}
  try{product=await get('/api/loan-product');}catch{notice('Условия продукта не загрузились. Обновите страницу перед анализом.');}
}
async function command(spec,form){
  if(mutating)return;
  if(spec.context.ai&&!mode){showError(new Error('Сначала загрузите режим сервера.'));return;}
  const hash=location.hash;
  mutating=true;
  const buttons=[...form.querySelectorAll('button')].map(b=>[b,b.disabled]);buttons.forEach(([b])=>b.disabled=true);
  notice('Отправляем: '+spec.context.label+'… Отмена ожидания не отменяет серверную операцию.');
  try{const result=await execute(spec);await completed(result,hash);}
  catch(error){showError(error,form);if(['CONFIRMATION_SUPERSEDED','DATA_VERSION_CONFLICT','REVIEW_STATE_CONFLICT','DIALOG_STATE_CONFLICT','ANALYSIS_ALREADY_COMPLETED'].includes(error.body?.code)&&location.hash===hash)await render();}
  finally{mutating=false;buttons.forEach(([b,disabled])=>b.disabled=disabled);recoveryView();}
}
async function completed(result,startedHash){
  const c=result.context;
  if(result.status!==202&&c.draft)clearDraft(c.draft);
  if(c.kind==='create')try{remember(result.data.id);}catch{/* URL also retains ID */}
  if(location.hash!==startedHash){notice('Команда завершена. Данные текущего экрана не заменены.',true);return;}
  let destination=location.hash;
  if(c.kind==='create')destination=entrepreneur.route(result.data.id);
  if(c.kind==='attempt')destination=entrepreneur.route(c.app,result.data.attemptId);
  if(c.kind==='analysis')destination=entrepreneur.route(c.app,c.attempt,result.data.operationId);
  const noChange=c.kind==='edit'&&raw(result.data.dataVersion)===String(c.baseVersion);
  notice(result.status===202?'Операция продолжается. Связь сохранена; можно проверить состояние или повторить исходную команду.':noChange?'Изменений нет: версия осталась прежней.':c.kind==='answer'?'Ответ сохранён. Для обработки нажмите «Обработать сведения / следующий вопрос».':'Команда сохранена. Актуальное состояние перечитано с сервера.',result.status!==202);
  if(location.hash!==destination)location.hash=destination;else await render();
  if(result.status===202)poll(result.key,startedHash,generation);
}
function recoveryView(){
  recovery.replaceChildren();let list;
  try{list=pending();}catch(error){showError(error);return;}
  if(!list.length)return;
  recovery.append(el('h2',{},'Сохранённые запросы для проверки и повтора'));
  for(const c of list){
    const row=el('section',{class:'card'},el('h3',{},c.context.label),text('Результат ещё не определён. Повтор отправляет тот же ключ и точное тело.'),el('p',{class:'id'},c.method+' '+c.url+' · ключ '+c.key));
    if(c.context.app)row.append(link('Открыть контекст',c.context.kind==='manager'?'#/manager/'+c.context.app+'/'+c.context.report:entrepreneur.route(c.context.app,c.context.attempt,c.context.kind==='analysis'?c.operationId:null)));
    row.append(button('Повторить сохранённый запрос',async()=>{
      if(mutating)return;if(c.context.ai&&!mode){showError(new Error('Сначала загрузите режим сервера.'));return;}
      const hash=location.hash;mutating=true;recoveryView();try{await completed(await replay(c.key),hash);}catch(error){showError(error);}finally{mutating=false;recoveryView();}
    },{class:'secondary','data-replay':c.key,disabled:mutating||isBusy(c.key)||(c.context.ai&&!mode)}));
    if(c.location)row.append(button('Проверить состояние',()=>check(c),{class:'secondary'}));recovery.append(row);
  }
}
async function check(c){
  const hash=location.hash;
  try{const data=await get(c.location);observed(c.key,data);if(location.hash===hash)await render();notice('Прочитано сохранённое состояние. GET не запускает AI или восстановление операции.');}catch(error){showError(error);}recoveryView();
}
async function poll(key,hash,turn){
  for(let i=0;i<8;i++){
    await new Promise(resolve=>setTimeout(resolve,1000));
    if(location.hash!==hash||turn!==generation)return;
    const c=pending().find(c=>c.key===key);if(!c?.location)return;
    try{const data=await get(c.location);if(observed(key,data)){await render();recoveryView();return;}}catch{return;}
  }
  notice('Ожидание остановлено. Операция могла продолжиться на сервере. Проверьте состояние или повторите сохранённый запрос.');recoveryView();
}
document.querySelector('.skip').addEventListener('click',e=>{e.preventDefault();main.focus();main.scrollIntoView();});
window.addEventListener('hashchange',()=>{noticeBox.replaceChildren();render(true);});
await config();await render(true);
