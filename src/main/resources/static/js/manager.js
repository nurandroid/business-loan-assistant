import {get,raw,integer,managerMaterials} from './api.js';
import {el,card,text,badge,button,field,link,money,date,label,applicationView,dialogue,factsView,analysisView} from './view.js';
import {readDraft,writeDraft} from './drafts.js';
export async function list(env,query) {
  const scope=query.get('scope') || 'current',status=query.get('status') || '';
  const params=new URLSearchParams({scope});if(status)params.set('status',status);
  const rows=await get('/api/manager/reviews?'+params);
  const root=el('div',{},el('h1',{},'Рассмотрение заявок'),text('Одна строка — один сохранённый успешный анализ. Вердикт AI и статус рассмотрения независимы.'));
  const filters=el('form',{class:'grid'},field('scope','Версии',scope,{options:[['current','Текущие'],['all','Все, включая историю']]}),field('status','Статус рассмотрения',status,{options:[['','Все'],['NEW','Новое'],['IN_PROGRESS','В работе'],['CLOSED','Закрыто']]}));
  filters.addEventListener('change',()=>{const q=new URLSearchParams({scope:filters.elements.scope.value});if(filters.elements.status.value)q.set('status',filters.elements.status.value);location.hash='#/manager?'+q;});
  root.append(card(filters,button('Обновить список',env.refresh,{class:'secondary',id:'refresh-reviews'})));
  root.append(card(rows.length?el('div',{class:'table-wrap'},el('table',{'aria-label':'Рассмотрение заявок'},el('thead',{},el('tr',{},['Бизнес','Сумма','Версия','Рекомендация AI','Рассмотрение','Дата анализа'].map(t=>el('th',{},t)))),el('tbody',{},rows.map(r=>el('tr',{'data-review':r.analysisOperationId},el('td',{},link(r.businessName,'#/manager/'+r.applicationId+'/'+r.analysisOperationId)),el('td',{class:'money'},money(r.requestedAmount)),el('td',{},raw(r.dataVersion)+(r.isCurrentDataVersion?'':' · история')),el('td',{},label(r.verdict)),el('td',{},badge(r.reviewStatus)),el('td',{},date(r.analysisCompletedAt))))))):el('p',{class:'empty',id:'empty-reviews'},'Заявок по выбранным фильтрам пока нет.')));return root;
}
export async function details(env,id,operationId) {
  const base='/api/manager/applications/'+encodeURIComponent(id)+'/reviews/'+encodeURIComponent(operationId),m=await managerMaterials(id,operationId);
  const root=el('div',{},link('← К списку', '#/manager'),el('div',{class:'row between'},el('h1',{},m.applicationVersion.businessName),button('Обновить материалы',env.refresh,{class:'secondary',id:'refresh-materials'})),badge(m.reviewStatus));
  if(!m.isCurrentDataVersion)root.append(el('div',{class:'info',id:'historical-review'},'Историческая версия '+raw(m.applicationVersion.dataVersion)+'. Текущая версия '+raw(m.currentDataVersion)+'. Новые действия недоступны.'));
  if(m.eligibility.confirmationSuperseded)root.append(el('div',{class:'info'},'Финансовые сведения заменены. Этот анализ сохранён в истории; новые действия недоступны.'));
  root.append(card(el('h2',{},'Сохранённая версия заявки'),applicationView(m.applicationVersion)),card(el('h2',{},'Диалог соответствующей попытки'),text('Попытка '+m.attempt.attemptId+' · версия '+raw(m.attempt.dataVersion)),dialogue(m.attempt)),card(el('details',{},el('summary',{},'Исходное предложение AI'),factsView(m.attempt.facts))),card(el('details',{},el('summary',{},'Подтверждённый предпринимателем снимок'),text('Подтверждение '+m.confirmation.confirmationId),factsView(m.confirmation.facts))),card(el('h2',{},'Сохранённый анализ и график'),analysisView(m.analysis)));
  const key='manager.'+operationId,saved=readDraft(key);
  let expected=saved?.expectedReviewStatus || m.reviewStatus;
  const form=el('form',{},field('comment','Комментарий менеджера (обязателен для закрытия)',saved?.comment || '',{area:true,maxlength:2000}));
  const persist=()=>writeDraft(key,{comment:form.elements.comment.value,expectedReviewStatus:expected});form.addEventListener('input',persist);
  const actions=el('div',{class:'row'});
  if(m.eligibility.closeAvailable){
    if(expected!==m.reviewStatus)form.append(el('div',{class:'info'},text('Серверный статус изменился на «'+label(m.reviewStatus)+'». Комментарий сохранён. Проверьте историю.'),button('Использовать текущий статус',e=>{expected=m.reviewStatus;persist();e.currentTarget.parentElement.replaceChildren(text('Выбран текущий статус. Действие отправляется отдельной кнопкой.'));},{id:'accept-review-status',class:'secondary'})));
    const take=button('Взять в работу',()=>act('take'),{id:'take-review',disabled:m.reviewStatus!=='NEW'}),close=button('Закрыть рассмотрение',()=>act('close'),{id:'close-review',disabled:!form.elements.comment.value.trim()});
    form.addEventListener('input',()=>close.disabled=!form.elements.comment.value.trim());actions.append(take,close);form.append(actions);
  }else form.append(text(m.reviewStatus==='CLOSED'?'Рассмотрение закрыто. История доступна ниже.':'Материалы доступны только для чтения.'));
  form.addEventListener('submit',e=>e.preventDefault());
  async function act(action){persist();if(action==='close'&&!form.elements.comment.value.trim())return;await env.command({url:base+'/'+action,body:{expectedDataVersion:m.applicationVersion.dataVersion,expectedReviewStatus:expected,comment:form.elements.comment.value},context:{kind:'manager',app:id,report:operationId,slot:key,draft:key,label:action==='take'?'Взять в работу':'Закрыть рассмотрение'}},form);}
  root.append(card(el('h2',{},'Действия менеджера'),form),card(el('h2',{},'История действий'),m.actions.length?m.actions.map(a=>el('div',{class:'history'},text((a.action==='TAKE'?'Взято в работу':'Закрыто')+' · '+label(a.fromStatus)+' → '+label(a.toStatus)),text(a.comment || 'Без комментария'),text(a.actor+' · '+date(a.createdAt)),el('span',{class:'id'},a.actionId))):text('Действий пока нет.')));return root;
}
