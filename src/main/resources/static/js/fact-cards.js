import {raw, integer, decimal, clone, stringify, request} from './api.js';
import {el,text,badge,button,field,names,evidence,label} from './view.js';
import {readDraft,writeDraft,clearDraft} from './drafts.js';
import {WORKSHOP} from './demo.js';
export function factsForm(env, app, attempt, confirmation=null) {
  const correction=Boolean(confirmation),source=confirmation?.facts || attempt.facts;
  const requiresPreview=correction&&env.mode!=='REAL';
  const key=correction?'correction.'+app.id+'.'+raw(confirmation.dataVersion)+'.'+attempt.attemptId+'.'+confirmation.confirmationId:'facts.'+app.id+'.'+raw(attempt.dataVersion)+'.'+attempt.attemptId;
  const saved=readDraft(key,correction?null:{kind:'facts',app:app.id,version:raw(attempt.dataVersion),attempt:attempt.attemptId,counts:Object.fromEntries(Object.entries(source).map(([name,f])=>[name,f.candidates.length]))});
  const form=el('form',{'data-testid':'facts-form'});
  if(correction)form.append(el('h2',{},'Исправить финансовые сведения'),text('Исправления ещё не применены; прежние материалы сохраняются.'));
  else form.append(text('Проверьте сведения. Если всё верно — подтвердите. Если есть ошибка — исправьте'));
  for(const [name,title] of Object.entries(names)) {
    const proposal=source[name],original={state:proposal.state,value:raw(proposal.value),period:proposal.period || 'MONTH',conflictDescription:proposal.conflictDescription || '',selected:proposal.candidates.map((_,i)=>i)},data=saved?.[name] || original;
    const textFact=name==='repaymentSource';
    const states=['KNOWN','UNKNOWN',...(['existingObligationPayments','repaymentSource'].includes(name)?['NONE']:[]),'CONFLICT'];
    const block=el('fieldset',{class:'fact','data-fact':name},el('legend',{},title),field(name+'-state','Состояние',data.state,{options:states.map(v=>[v,label(v)])}),field(name+'-value',textFact?'Значение':'Значение, RUB (точка для копеек)',data.value,{area:textFact,inputmode:textFact?'text':'decimal'}));
    if(!textFact)block.append(field(name+'-period','Период',data.period,{options:(name==='monthlyRevenue'?['MONTH']:['MONTH','YEAR']).map(v=>[v,label(v)])}));
    block.append(field(name+'-conflict','Пояснение противоречия',data.conflictDescription,{area:true,maxlength:512}),el('span',{'data-error':name,class:'field-error'}));
    const refs=el('details',{},el('summary',{},'Исходные свидетельства: '+proposal.candidates.length));
    proposal.candidates.forEach((c,i)=>refs.append(el('label',{class:'evidence'},el('input',{type:'checkbox',name:name+'-candidate',value:String(i),checked:data.selected.includes(i)}),'Оставить свидетельство '+(i+1),evidence([c]))));
    block.append(refs);
    block.querySelector('legend').remove();
    const editor=el('div',{'data-editor':name},...block.childNodes);
    editor.hidden=!saved?.[name];
    block.append(el('legend',{},title),el('small',{},correction?'Подтверждённые сведения':'Предложение помощника'),badge(original.state),text(original.state==='KNOWN'?(name==='repaymentSource'?original.value:raw(original.value)+(original.period?' RUB · '+label(original.period):'')):'Значение не указано'),text(proposal.conflictDescription),el('details',{},el('summary',{},'Источники и исходные слова'),evidence(proposal.candidates)),button('Исправить',()=>{editor.hidden=false;editor.querySelector('select').focus();},{class:'secondary','data-edit-fact':name}),editor);
    editor.prepend(text('Ваши правки ещё не подтверждены'));
    editor.append(button('Вернуть как было',()=>{
      for(const part of ['state','value','period','conflict']){const input=editor.querySelector('[name="'+name+'-'+part+'"]');if(input)input.value=part==='conflict'?original.conflictDescription:original[part];}
      editor.querySelectorAll('input[type=checkbox]').forEach(c=>c.checked=true);update();persist();
    },{class:'secondary'}));
    if(correction&&name==='existingObligationPayments'&&env.mode==='DEMO'&&app.businessDescription===WORKSHOP.businessDescription){
      // Educational helper: it only fills this card's fields; preview, confirmation and analysis stay separate actions.
      const fillBox=el('div',{'aria-live':'polite'});
      const apply=()=>{
        form.elements.namedItem(name+'-state').value='KNOWN';form.elements.namedItem(name+'-value').value='50000';form.elements.namedItem(name+'-period').value='MONTH';
        update();persist();form.elements.namedItem(name+'-value').focus();
      };
      editor.append(el('div',{class:'demo-help'},text('Учебная подстановка: платёж 50000 RUB в месяц. Она только заполняет поля этой карточки; проверка и подтверждение выполняются отдельными действиями.'),
        button('Подставить 50000 RUB в месяц',()=>{
          const s=form.elements.namedItem(name+'-state').value,v=form.elements.namedItem(name+'-value').value,p=form.elements.namedItem(name+'-period').value;
          const edited=(s!==original.state||v!==original.value||p!==original.period)&&!(s==='KNOWN'&&v==='50000'&&p==='MONTH');
          if(!edited){apply();return;}
          const replace=button('Заменить на 50000',()=>{fillBox.replaceChildren();apply();},{id:'confirm-payment-replace'});
          fillBox.replaceChildren(el('div',{class:'info',role:'group','aria-label':'Заменить значение платежа'},text('В карточке уже есть ваше значение. Заменить его на 50000 RUB в месяц?'),replace,button('Оставить моё значение',()=>fillBox.replaceChildren(),{class:'secondary',id:'cancel-payment-replace'})));
          replace.focus();
        },{id:'fill-demo-payment',class:'secondary'}),fillBox));
    }
    function update(){
      const state=form.elements.namedItem(name+'-state').value;
      const value=form.elements.namedItem(name+'-value');value.disabled=state!=='KNOWN';value.parentElement.hidden=state!=='KNOWN';
      if(!textFact){const period=form.elements.namedItem(name+'-period');period.disabled=state!=='KNOWN';period.parentElement.hidden=state!=='KNOWN';}
      const conflict=form.elements.namedItem(name+'-conflict');conflict.disabled=state!=='CONFLICT';conflict.parentElement.hidden=state!=='CONFLICT';
    }
    form.append(block);form.elements.namedItem(name+'-state').addEventListener('change',update);update();
  }
  function data(){const result={};for(const name of Object.keys(names))result[name]={state:form.elements.namedItem(name+'-state').value,value:form.elements.namedItem(name+'-value').value,period:name==='repaymentSource'?null:form.elements.namedItem(name+'-period').value,conflictDescription:form.elements.namedItem(name+'-conflict').value,selected:[...form.querySelectorAll('input[name="'+name+'-candidate"]:checked')].map(n=>integer(n.value))};return result;}
  let previewBytes=null,inputRevision=0;
  const previewMessage=el('div',{'aria-live':'polite'});
  const submit=el('button',{type:'submit',id:correction?'confirm-correction':'confirm-facts',disabled:requiresPreview},correction?'Подтвердить исправления':'Подтвердить сведения');
  function persist(){inputRevision++;previewBytes=null;if(requiresPreview)submit.disabled=true;previewMessage.replaceChildren(text('Ввод изменён. Проверьте актуальные исправления перед подтверждением.'));if(!writeDraft(key,data()))env.notice('Черновик не сохранён в браузере. Ваш ввод остаётся на экране.');}
  form.addEventListener('input',persist);form.addEventListener('change',persist);
  function body(){const input=data(),facts=clone(source);
    for(const [name,d] of Object.entries(input)) {
      const f=facts[name];f.state=d.state;
      try{f.value=d.state==='KNOWN'?(name==='repaymentSource'?d.value:decimal(d.value)):null;}
      catch(error){error.body={code:'VALIDATION_FAILED',fieldErrors:[{field:'facts.'+name+'.value',message:'invalid number'}]};throw error;}
      if(name!=='repaymentSource')f.period=d.state==='KNOWN'?d.period:null;
      f.conflictDescription=d.state==='CONFLICT'?d.conflictDescription:null;
      f.candidates=d.selected.map(i=>clone(source[name].candidates[i]));
    }
    // Separate contracts: primary references cannot contain inherited USER_EDIT.
    if(!correction&&Object.values(facts).some(f=>f.candidates.some(c=>c.origin==='USER_EDIT')))throw new Error('Первичное подтверждение принимает только исходные свидетельства.');
    return {expectedDataVersion:correction?confirmation.dataVersion:attempt.dataVersion,facts};
  }
  const url='/api/applications/'+app.id+'/fact-attempts/'+attempt.attemptId+'/confirmations'+(correction?'/'+confirmation.confirmationId+'/corrections':'');
  if(requiresPreview)form.append(button('Проверить исправления',async e=>{
    const control=e.currentTarget;control.disabled=true;
    try{
      const bytes=stringify(body()),revision=inputRevision;const {data:preview}=await request('POST',url+'/preview',bytes);
      if(!env.current()||revision!==inputRevision||bytes!==stringify(body()))return;
      previewBytes=bytes;submit.disabled=false;
      previewMessage.replaceChildren(text(preview.hasChanges?'Изменения проверены.':'Сведения не изменились; окончательно это проверит сервер при подтверждении.'),text(preview.analysisCapability.supported?'Сведения проверены. Предварительный результат запрашивается отдельным действием.':'Для этих сведений нет подготовленного учебного анализа. Можно сохранить корректные сведения; результат от других данных показан не будет.'));
    }catch(error){if(env.current())env.error(error,form);}finally{control.disabled=false;}
  },{class:'secondary',id:'preview-correction'}),previewMessage);
  form.append(text('Неизвестно не означает ноль. Периоды и валюта не пересчитываются. Сервер проверяет сведения и сам фиксирует ваши правки.'),text(correction?'После подтверждения новые действия менеджера по прежним материалам станут недоступны. Чтобы продолжить рассмотрение обновлённых сведений, получите новый предварительный результат. Уже сохранённая история останется':'Это сведения с ваших слов. Подтверждение не означает одобрение кредита'),submit);
  if(correction)form.append(button('Отказаться от исправлений',()=>{clearDraft(key);location.hash=location.hash.replace(/&screen=correction/,'');},{class:'secondary'}));
  form.addEventListener('submit',async e=>{e.preventDefault();writeDraft(key,data());try{
    const payload=body();
    if(requiresPreview&&previewBytes!==stringify(payload))throw new Error('Проверьте актуальные исправления перед подтверждением.');
    await env.command({url,body:payload,context:{kind:correction?'correction':'confirm',app:app.id,attempt:attempt.attemptId,confirmation:confirmation?.confirmationId,slot:key,draft:key,label:correction?'Подтверждение исправлений':'Подтверждение сведений'}},form);
  }catch(error){env.error(error,form);}});return form;
}
