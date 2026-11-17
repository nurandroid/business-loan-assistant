import {get,raw,managerMaterials} from './api.js';
import {el,card,text,badge,button,field,link,money,date,label,applicationView,dialogue,factsView,analysisView,names} from './view.js';
import {readDraft,writeDraft} from './drafts.js';
import {commands} from './commands.js';
const volatileDrafts=new Map();
function copies(report){
  const saved=readDraft('managerUnsent.'+report);
  return (Array.isArray(saved)?saved:saved?[saved]:[]).filter(c=>typeof c?.comment==='string');
}
function commandForDraft(key,draft){
  try{return commands().filter(c=>c.context?.kind==='manager'&&c.context.draft===key&&c.context.app===draft.app&&c.context.report===draft.report&&(()=>{
    if(draft.editToken)return c.context.draftSnapshot===JSON.stringify(draft);
    try{const old=JSON.parse(c.context.draftSnapshot);return Object.keys(old).length===2&&old.comment===draft.comment&&old.expectedReviewStatus===draft.expectedReviewStatus;}catch{return false;}
  })());}catch{return [];}
}
export function completedDraft(key,snapshot,commandKey){
  if(typeof commandKey!=='string')return;
  if(JSON.stringify(volatileDrafts.get(key))===snapshot)volatileDrafts.delete(key);
  const report=key.slice('manager.'.length),retained=copies(report).flatMap(c=>{
    if(c.commandKey!==commandKey)return [c];
    if(!c.uncertain&&c.sourceSnapshot===snapshot)return [];
    return [{...c,settled:true}];
  });
  writeDraft('managerUnsent.'+report,retained);
}
const statuses=['NEW','IN_PROGRESS','CLOSED'];
function filters(query){
  const saved=readDraft('navigation.managerFilters') || {};
  const source=query.size?Object.fromEntries(query):saved;
  return {scope:['current','all'].includes(source.scope)?source.scope:'current',confirmationScope:['active','all'].includes(source.confirmationScope)?source.confirmationScope:'active',status:statuses.includes(source.status)?source.status:''};
}
function params(f){const q=new URLSearchParams({scope:f.scope,confirmationScope:f.confirmationScope});if(f.status)q.set('status',f.status);return q;}
function route(id,op,f){return '#/manager/'+id+'/'+op+'?'+params(f);}
function disclosure(title,...nodes){return el('details',{},el('summary',{},title),...nodes);}
export async function list(env,query){
  const f=filters(query);writeDraft('navigation.managerFilters',f);
  const rows=await get('/api/manager/reviews?'+params(f));
  const root=el('div',{},el('h1',{},'Рассмотрение заявок'),text('Одна строка — один сохранённый успешный анализ. Вердикт AI и состояние рассмотрения независимы.'));
  const form=el('form',{class:'grid'},field('scope','Данные заявки',f.scope,{options:[['current','Текущие'],['all','Текущие и прежние']]}),field('confirmationScope','Подтверждённые сведения',f.confirmationScope,{options:[['active','Действующие'],['all','Действующие и заменённые']]}),field('status','Рассмотрение',f.status,{options:[['','Все состояния'],['NEW','Ожидает рассмотрения'],['IN_PROGRESS','В работе'],['CLOSED','Завершено']]}));
  form.addEventListener('submit',e=>e.preventDefault());
  form.addEventListener('change',()=>location.hash='#/manager?'+params(Object.fromEntries(new FormData(form))));
  root.append(card(form,button('Обновить список',env.refresh,{class:'secondary',id:'refresh-reviews'})));
  const table=el('table',{'aria-label':'Рассмотрение заявок'},el('thead',{},el('tr',{},['Бизнес','Сумма и срок','Дата результата','Предварительный вердикт AI','Рассмотрение','Материалы'].map(t=>el('th',{},t)))),el('tbody',{},rows.map(r=>el('tr',{'data-review':r.analysisOperationId},el('td',{},link(r.businessName,route(r.applicationId,r.analysisOperationId,f))),el('td',{},money(r.requestedAmount),text(raw(r.termMonths)+' мес.')),el('td',{},date(r.analysisCompletedAt)),el('td',{},label(r.verdict)),el('td',{},badge(r.reviewStatus)),el('td',{},!r.isCurrentDataVersion||r.eligibility.confirmationSuperseded?'Прежние материалы':'Действующие',disclosure('Технические данные',text('Заявка '+r.applicationId+' · анализ '+r.analysisOperationId),text('Версия '+raw(r.dataVersion))))))));
  root.append(card(rows.length?el('div',{class:'table-wrap',tabindex:'0'},table):el('div',{class:'empty',id:'empty-reviews'},text('По выбранным фильтрам успешных материалов нет. Попробуйте изменить данные заявки, подтверждённые сведения или состояние рассмотрения.'),link('Посмотреть также прежние материалы','#/manager?scope=all&confirmationScope=all'))));return root;
}
function copyText(value,env){return button('Копировать комментарий',async()=>{try{await navigator.clipboard.writeText(value);env.notice('Комментарий скопирован.');}catch{env.notice('Копирование недоступно. Выделите сохранённый текст.');}},{class:'secondary'});}
function unsent(copy,env){
  const uncertain=copy.uncertain||!copy.sourceSnapshot;
  return card(el('h2',{},uncertain?'Локальный текст для проверки':'Ваш несохранённый комментарий'),text(copy.comment),copyText(copy.comment,env),text(uncertain?(copy.settled?'Действие сохранено. Локальный текст оставлен для проверки и копирования: прежних метаданных недостаточно, чтобы отличить отправленный текст от нового ввода.':'Принадлежность локального текста отправленному действию не установлена. Проверьте историю или исход сохранённого запроса. Текст оставлен для копирования.'):'Текст относится к прежнему контексту. Он не перенесён в новое действие.'));
}
function reportView(m){
  const report=analysisView({...m.analysis,loanTerms:null,repaymentPlan:null},{compact:true});
  report.lastElementChild?.remove(); // Identity is presented in the separate technical section.
  report.querySelectorAll('details').forEach(d=>{if(!d.querySelector('li'))d.remove();});
  const anchors={'/application/':'#manager-application','/confirmation/facts/':'#manager-facts','/loanTerms':'#manager-calculation','/repaymentPlan':'#manager-calculation'};
  for(const key of ['positiveFactors','riskFactors','contradictions','missingInformation','stopFactors']){
    for(const factor of m.analysis.report[key]){
      const li=[...report.querySelectorAll('li')].find(n=>n.querySelector('p')?.textContent===factor.text);
      if(li)for(const ref of factor.inputRefs){const sourceTitle=names[ref.split('/').at(-1)] || (ref.startsWith('/application/')?'Исходная заявка':ref.startsWith('/loanTerms')?'Условия кредита':'График платежей');const a=link(sourceTitle,Object.entries(anchors).find(([prefix])=>ref.startsWith(prefix))?.[1]||'#manager-facts');a.addEventListener('click',e=>{e.preventDefault();const target=document.querySelector(a.getAttribute('href'));for(let parent=target;parent;parent=parent.parentElement)if(parent.tagName==='DETAILS')parent.open=true;target?.scrollIntoView();target?.focus();});li.append(a,' ');}
    }
  }
  return card(el('h2',{},'Анализ AI-помощника'),report);
}
function confirmedFacts(m){
  return card(el('h2',{id:'manager-facts',tabindex:'-1'},'Подтверждённые сведения предпринимателя'),text('Подтверждение предпринимателем не означает внешнюю проверку достоверности.'),Object.entries(names).map(([name,title])=>{
    const f=m.confirmation.facts[name];
    const sources=f.candidates.map(c=>{
      const source=c.origin==='SOURCE_TEXT'?m.applicationVersion.businessDescription:c.origin==='USER_ANSWER'?m.attempt.dialogue.find(d=>raw(d.question.round)===raw(c.round))?.answer?.text:null;
      return el('div',{class:'evidence'},text(({SOURCE_TEXT:'Из описания бизнеса',USER_ANSWER:'Из ответа предпринимателя',USER_EDIT:'Исправлено предпринимателем'})[c.origin]||raw(c.origin)),text(c.quote || 'Цитата отсутствует.'),text('Заявлено: '+raw(c.submittedValue)+(c.period?' · '+label(c.period):'')),source?disclosure('Полный источник',text(source)):text('Полный текст источника отсутствует.'));
    });
    return el('section',{class:'fact'},el('h3',{},title),badge(f.state),text(f.value==null?'Значение не указано':name==='repaymentSource'?f.value:money(f.value)),f.period?text(label(f.period)):null,f.conflictDescription?text(f.conflictDescription):null,disclosure('Источники и цитаты',sources.length?sources:text('Источник отсутствует.')));
  }));
}
async function related(m,id,op,f,env){
  const box=card(el('h2',{},'Связанные материалы'));
  async function load(){
    box.replaceChildren(el('h2',{},'Связанные материалы'),text('Читаем связи…'));
    try{
      let candidates=[];
      if(m.isCurrentDataVersion&&m.eligibility.currentSuccessorId){
        candidates=m.eligibility.linkedSuccessfulReviews.filter(r=>r.confirmationId===m.eligibility.currentSuccessorId&&r.analysisOperationId!==op);
        if(!candidates.length){const chain=await get('/api/applications/'+id+'/fact-attempts/'+m.attempt.attemptId+'/confirmations');candidates=chain.nodes.find(n=>n.confirmationId===chain.currentConfirmationId)?.analyses.filter(a=>a.status==='SUCCEEDED')||[];}
      }
      box.replaceChildren(el('h2',{},'Связанные материалы'));
      const nav=el('div',{class:'row'});
      if(candidates.length===1)nav.append(link('Открыть обновлённые материалы',route(id,candidates[0].analysisOperationId,f)));
      else if(candidates.length)box.append(text('Выберите конкретный результат по действующим сведениям:'),...candidates.map((r,i)=>el('div',{},link('Результат '+(i+1)+' · '+label(r.reviewStatus),route(id,r.analysisOperationId,f)),disclosure('О результате',text('Продукт '+r.productVersion+' · анализ '+r.analysisOperationId)))));
      else box.append(text(m.eligibility.confirmationSuperseded&&m.isCurrentDataVersion?'Сведения обновлены. Готового успешного результата по действующим сведениям ещё нет.':'Связанный обновлённый результат не установлен. Независимые уточнения не заменяют друг друга.'));
      nav.append(link('К списку материалов','#/manager?'+params(f)));box.append(nav);
    }catch(error){box.replaceChildren(el('h2',{},'Связанные материалы'),text('Не удалось прочитать связи: '+error.message),button('Повторить чтение связей',load,{class:'secondary'}));}
  }
  await load();return box;
}
export async function details(env,id,operationId,query=new URLSearchParams()){
  const f=filters(query),base='/api/manager/applications/'+encodeURIComponent(id)+'/reviews/'+encodeURIComponent(operationId),m=await managerMaterials(id,operationId);
  const a=m.applicationVersion,historical=!m.isCurrentDataVersion||m.eligibility.confirmationSuperseded;
  const root=el('div',{},link('← К списку','#/manager?'+params(f)),el('div',{class:'row between'},el('h1',{},a.businessName),button('Обновить материалы',env.refresh,{class:'secondary',id:'refresh-materials'})),text(money(a.requestedAmount)+' · '+raw(a.termMonths)+' мес. · '+a.loanPurpose),badge(m.reviewStatus));
  if(historical)root.append(el('div',{class:'info',id:'historical-review'},'Прежние материалы: '+(!m.isCurrentDataVersion?'исходная заявка изменилась. ':'')+(m.eligibility.confirmationSuperseded?'подтверждённые сведения заменены. ':'')+'Чтение доступно, новые действия запрещены.'));
  const main=el('div',{class:'manager-main'},reportView(m),confirmedFacts(m),card(el('h2',{id:'manager-calculation',tabindex:'-1'},'Расчёт кредита'),analysisView({...m.analysis,report:null},{compact:true})));
  const calc=main.querySelector('#manager-calculation').parentElement;calc.querySelector('[data-analysis-status] > .badge')?.remove();const identity=calc.querySelector('[data-analysis-status] > details:last-child');if(identity?.textContent.includes('О результате'))identity.remove();
  const side=el('aside',{'aria-label':'Рассмотрение',class:'manager-actions'},card(el('h2',{},'Рассмотрение'),badge(m.reviewStatus)));
  const key='manager.'+operationId,scope={kind:'manager',app:id,report:operationId,version:raw(a.dataVersion)},candidate=volatileDrafts.get(key)||readDraft(key,scope);
  const saved=candidate&&typeof candidate.comment==='string'&&statuses.includes(candidate.expectedReviewStatus)&&candidate.app===id&&candidate.report===operationId&&typeof candidate.version==='string'?candidate:null;
  if(saved&&!writeDraft(key,saved))env.notice('Черновик не сохранён в браузере. Текст доступен на экране; после закрытия вкладки сохранность не гарантируется.');
  const mismatch=saved&&(saved.version!==raw(a.dataVersion)||saved.expectedReviewStatus!==m.reviewStatus);
  let retained=copies(operationId);
  if(saved?.comment&&(mismatch||!m.eligibility.closeAvailable)){
    const sourceSnapshot=JSON.stringify(saved);
    if(!retained.some(c=>c.sourceSnapshot===sourceSnapshot)){
      const matches=commandForDraft(key,saved),owner=matches.length===1?matches[0]:null;
      retained.push({comment:saved.comment,sourceSnapshot,uncertain:!saved.editToken,commandKey:owner?.key,settled:owner?.state==='done'});
      if(!writeDraft('managerUnsent.'+operationId,retained))env.notice('Локальная копия не сохранена в браузере. Текст доступен на экране.');
    }
  }
  retained.forEach(c=>side.append(unsent(c,env)));
  const closeAction=m.actions.find(x=>x.action==='CLOSE');if(closeAction)side.append(card(el('h2',{},'Комментарий при завершении рассмотрения'),text(closeAction.comment)));
  if(m.eligibility.closeAvailable){
    const form=el('form',{},field('comment','Комментарий менеджера',mismatch?'':saved?.comment||'',{area:true,maxlength:2000}),text('Текст сохранится с выбранным действием. Комментарий при завершении увидит предприниматель'),text('После завершения изменить комментарий нельзя. Это завершение рассмотрения материалов, не выдача кредита'));
    const persist=()=>{const draft={comment:form.elements.comment.value,expectedReviewStatus:m.reviewStatus,app:id,report:operationId,version:raw(a.dataVersion),editToken:[...crypto.getRandomValues(new Uint32Array(4))].join('-')};volatileDrafts.set(key,draft);const ok=writeDraft(key,draft);if(!ok)env.notice('Черновик не сохранён в браузере. Текст остаётся на экране; после закрытия вкладки сохранность не гарантируется.');return ok;};
    const actions=el('div',{class:'row'}),close=button('Завершить рассмотрение',()=>act('close'),{id:'close-review',disabled:!form.elements.comment.value.trim()});
    if(m.eligibility.takeAvailable)actions.append(button('Взять в работу',()=>act('take'),{id:'take-review'}));actions.append(close);form.append(actions);
    form.addEventListener('input',()=>{persist();close.disabled=!form.elements.comment.value.trim();});form.addEventListener('submit',e=>e.preventDefault());
    async function act(action){persist();if(action==='close'&&!form.elements.comment.value.trim())return;await env.command({url:base+'/'+action,body:{expectedDataVersion:a.dataVersion,expectedReviewStatus:m.reviewStatus,comment:form.elements.comment.value},context:{kind:'manager',app:id,report:operationId,slot:key,draft:key,draftSnapshot:JSON.stringify(volatileDrafts.get(key)),label:action==='take'?'Взять в работу':'Завершить рассмотрение'}},form);}
    side.append(card(form));
  }
  root.append(el('div',{class:'manager-layout'},main,side));
  if(historical)root.append(await related(m,id,operationId,f,env));
  root.append(disclosure('Дополнительные материалы',el('details',{id:'manager-application',tabindex:'-1'},el('summary',{},'Исходная заявка'),applicationView(a)),disclosure('Полный разговор',dialogue(m.attempt)),disclosure('Исходное предложение AI',factsView(m.attempt.facts))),disclosure('История действий',m.actions.length?m.actions.map(x=>el('div',{class:'history'},text((x.action==='TAKE'?'Взято в работу':'Рассмотрение завершено')+' · '+date(x.createdAt)),text(x.comment||'Без комментария'))):text('Действий пока нет.')),disclosure('Технические данные',text('Заявка '+id+' · версия '+raw(a.dataVersion)+' · текущая версия '+raw(m.currentDataVersion)),text('Анализ '+operationId+' · подтверждение '+m.confirmation.confirmationId+' · попытка '+m.attempt.attemptId),text('Продукт '+m.analysis.loanTerms.productVersion),...m.actions.map(x=>text(x.actionId+' · '+x.actor))));return root;
}
