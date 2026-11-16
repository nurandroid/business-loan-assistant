import {raw} from './api.js';
import {el,text,money} from './view.js';

export function journey(stage, app) {
  return el('div',{},el('ol',{class:'steps','aria-label':'Путь заявки'},['Заявка','Уточнение','Проверка','Результат','Рассмотрение'].map(s=>el('li',{'aria-current':s===stage?'step':null},s))),app?el('aside',{class:'business-context','aria-label':'Выбранная заявка'},el('strong',{},app.businessName),text(money(app.requestedAmount)+' · '+raw(app.termMonths)+' мес. · версия '+raw(app.dataVersion))):null);
}

// These two concrete user gestures reuse the durable command sender for every step.
// No refresh or GET calls either function; an interrupted chain needs a new gesture.
export async function startAssistant(env, form, app, createSpec) {
  return env.action(form,async send=>{
    if(createSpec) app=(await send(createSpec)).data;
    const base='/api/applications/'+app.id;
    const attempt=(await send({url:base+'/fact-attempts',body:{dataVersion:app.dataVersion},context:{kind:'attempt',app:app.id,slot:'attempt.'+app.id,label:'Готовим уточнение'}})).data;
    await send({url:base+'/fact-attempts/'+attempt.attemptId+'/advance',body:{expectedDataVersion:attempt.dataVersion},context:{kind:'advance',app:app.id,attempt:attempt.attemptId,slot:'advance.'+attempt.attemptId,label:'Уточняем сведения',ai:true}});
  });
}
export async function sendAnswer(env, form, app, attempt, question, key) {
  return env.action(form,async send=>{
    const base='/api/applications/'+app.id+'/fact-attempts/'+attempt.attemptId;
    await send({url:base+'/answers',body:{round:question.round,questionId:question.questionId,answer:form.elements.answer.value},context:{kind:'answer',app:app.id,attempt:attempt.attemptId,slot:key,draft:key,label:'Сохраняем ответ'}});
    env.notice('Ответ сохранён. Обрабатываем его для следующего шага…');
    await send({url:base+'/advance',body:{expectedDataVersion:attempt.dataVersion},context:{kind:'advance',app:app.id,attempt:attempt.attemptId,slot:'advance.'+attempt.attemptId,label:'Обрабатываем сохранённый ответ',ai:true}});
  });
}
