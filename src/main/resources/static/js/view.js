import {raw, integer} from './api.js';
export const names = {monthlyRevenue:'Месячная выручка', operatingExpenses:'Операционные расходы', existingObligationPayments:'Платежи по обязательствам', repaymentSource:'Источник погашения'};
const labels = {KNOWN:'Известно',UNKNOWN:'Неизвестно',NONE:'Явно отсутствует',CONFLICT:'Противоречие',MONTH:'в месяц',YEAR:'в год',NEW:'Ожидает рассмотрения',IN_PROGRESS:'В работе',CLOSED:'Рассмотрение завершено',COLLECTING:'Ожидается обработка',AWAITING_ANSWER:'Ожидается ответ',SUMMARY_READY:'Сводка готова',CONFIRMED:'Подтверждено',SUPERSEDED:'Историческая попытка',RUNNING:'Обрабатывается',FAILED:'Техническая ошибка',SUCCEEDED:'Готово',RECOMMEND_FOR_REVIEW:'Рекомендуется к рассмотрению',NOT_RECOMMENDED:'Не рекомендуется',INSUFFICIENT_INFORMATION:'Недостаточно информации',SOURCE_TEXT:'Описание бизнеса',USER_ANSWER:'Ответ предпринимателя',USER_EDIT:'Правка предпринимателя'};
export const label = v => labels[v] || raw(v);
export function el(tag, attrs={}, ...children) {
  const node = document.createElement(tag);
  for (const [key,value] of Object.entries(attrs)) {
    if (value == null) continue;
    if (key.startsWith('on')) node.addEventListener(key.slice(2),value);
    else if (key === 'class') node.className=value;
    else if (key === 'checked' || key === 'disabled') node[key]=value;
    else node.setAttribute(key,value);
  }
  for (const child of children.flat(Infinity)) if (child != null) node.append(child instanceof Node ? child : document.createTextNode(String(child)));
  return node;
}
export const card = (...children) => el('section',{class:'card'},...children);
export const text = value => el('p',{class:'pre'},raw(value));
export const badge = value => el('span',{class:'badge'},label(value));
export const button = (title, action, attrs={}) => el('button',{type:'button',onclick:action,...attrs},title);
export const link = (title, href) => el('a',{href},title);
export const date = value => value ? new Date(value).toLocaleString('ru-RU') : '—';
function inputRef(path) {
  const applicationFields={businessName:'Название бизнеса',industry:'Отрасль',businessAgeMonths:'Возраст бизнеса',requestedAmount:'Сумма кредита',termMonths:'Срок кредита',loanPurpose:'Цель кредита',businessDescription:'Описание бизнеса'};
  if(path.startsWith('/application/'))return applicationFields[path.split('/')[2]] || 'Сведения заявки';
  if(path.startsWith('/confirmation/facts/'))return names[path.split('/')[3]] || 'Подтверждённые сведения';
  if(path.startsWith('/loanTerms'))return 'Сохранённые условия продукта';
  if(path.startsWith('/repaymentPlan'))return 'Сохранённый график платежей';
  return 'Подтверждённые сведения';
}
export function money(value) {
  if (value == null) return '—';
  const s=raw(value);
  if (!/^\d+(\.\d+)?$/.test(s)) return s + ' RUB';
  const [whole,fraction] = s.split('.');
  return whole.replace(/\B(?=(\d{3})+(?!\d))/g,'\u202f')+(fraction ? ','+fraction : '')+' RUB';
}
export function field(name, title, value='', {area=false, options, ...attrs}={}) {
  const input = options ? el('select',{id:name,name,...attrs}, options.map(([v,t])=>el('option',{value:v},t))) : el(area?'textarea':'input',{id:name,name,...attrs});
  input.value=raw(value);
  const error=el('span',{class:'field-error',id:name+'-error','data-error':name});
  input.setAttribute('aria-describedby',name+'-error');
  return el('div',{},el('label',{for:name},title),input,error);
}
export function errors(form, error) {
  form.querySelectorAll('[data-error]').forEach(n=>n.textContent='');
  form.querySelectorAll('[aria-invalid]').forEach(n=>n.removeAttribute('aria-invalid'));
  for (const f of error.body?.fieldErrors || []) {
    const path=f.field.replace(/^facts\./,'');
    const target = [...form.querySelectorAll('[data-error]')].find(n=>n.dataset.error === path || n.dataset.error === path.split('.')[0]);
    if (target) {
      const required=/required|blank/.test(f.message);
      const unicode=/UTF-16|U\+0000|NUL|surrogate/.test(f.message);
      target.textContent=required?'Заполните обязательное поле.':unicode?'Проверьте длину текста и уберите недопустимые символы.':'Проверьте значение, допустимые границы и связанные свидетельства.';
      const editor=target.closest('fieldset')?.querySelector('[data-editor]');if(editor)editor.hidden=false;
      const input=form.elements?.namedItem(path.replaceAll('.','-')) || target.parentElement.querySelector('input,textarea,select');input?.setAttribute('aria-invalid','true');
    }
  }
  form.querySelector('[aria-invalid]')?.focus();
}
export function errorMessage(error) {
  const code=error.body?.code;
  const messages={CONFIRMATION_SUPERSEDED:'Финансовые сведения заменены. Проверьте текущее подтверждение и сохранённые анализы.',DEMO_UNSUPPORTED_INPUT:'Для этих сведений нет подготовленного учебного анализа. Исправления сохранены; результат не подменяется.',NO_FACT_CHANGES:'Изменений финансовых сведений нет. Новая запись не создана.',DATA_VERSION_CONFLICT:'Версия заявки изменилась. Серверные данные обновлены; введённый текст сохранён. Сравните данные перед повтором.',REVIEW_STATE_CONFLICT:'Состояние рассмотрения изменилось. Данные обновлены, комментарий сохранён.',DIALOG_STATE_CONFLICT:'Состояние уточнения изменилось. Проверьте актуальную попытку.',ANALYSIS_ALREADY_COMPLETED:'Для этого подтверждения и продукта уже есть успешный отчёт. Откройте его в истории анализов.',OPERATION_IN_PROGRESS:'Операция ещё выполняется. Проверьте состояние или повторите сохранённый запрос.',VALIDATION_FAILED:'Проверьте отмеченные поля. Введённые данные сохранены.',AI_BUDGET_EXCEEDED:'Сведения сохранены. Обработка сейчас недоступна: недостаточно бюджета приложения.'};
  const other={APPLICATION_NOT_FOUND:'Заявка с этим ID не найдена.',FACT_ATTEMPT_NOT_FOUND:'Попытка уточнения не найдена.',FACT_CONFIRMATION_NOT_FOUND:'Подтверждение не найдено.',ANALYSIS_NOT_FOUND:'Сохранённый анализ не найден.',REVIEW_NOT_FOUND:'Материалы рассмотрения не найдены.',MANAGER_ACTION_NOT_FOUND:'Действие менеджера не найдено.',INVALID_REQUEST:'Проверьте ID и введённые данные: сервер не принял запрос.',INVALID_APPLICATION_STATE:'Текущее состояние заявки не позволяет выполнить действие. Обновите данные.',PRODUCT_VERSION_CONFLICT:'Условия продукта изменились. Обновите страницу и проверьте новый продукт.',IDEMPOTENCY_KEY_CONFLICT:'Сохранённый ключ уже связан с другим запросом. Проверьте исходную команду.',INTERNAL_ERROR:'На сервере произошла техническая ошибка. Проверьте состояние и используйте сохранённый повтор.'};
  return messages[code] || other[code] || (code?'Не удалось выполнить запрос. Код сервера: '+code+'.':error instanceof TypeError || error.name === 'AbortError' ? 'Ответ не получен. Сервер мог сохранить команду. Повторите сохранённый запрос с тем же ключом.' : error.message);
}
export function factsView(facts) {
  if (!facts) return text('Сведения ещё не подготовлены.');
  return el('div',{},Object.entries(names).map(([name,title])=>el('div',{class:'fact'},el('h3',{},title),badge(facts[name].state),text(name==='repaymentSource'?facts[name].value:money(facts[name].value)),facts[name].period?text(label(facts[name].period)):null,text(facts[name].conflictDescription),evidence(facts[name].candidates))));
}
export function evidence(candidates) {
  return el('div',{},candidates.map(c=>el('div',{class:'evidence'},label(c.origin)+' · версия '+raw(c.dataVersion)+(c.round?' · раунд '+raw(c.round):''),text(c.quote),text('Заявлено: '+raw(c.submittedValue)+(c.period?' · '+label(c.period):'')),el('span',{class:'id'},'Попытка '+c.attemptId))));
}
export function dialogue(attempt) {
  return el('div',{},attempt.dialogue.map(d=>el('div',{class:'history'},el('h3',{},'Раунд '+raw(d.question.round)),text(d.question.text),d.answer?el('div',{},el('strong',{},'Сохранённый ответ'),text(d.answer.text),el('small',{},date(d.answer.acceptedAt))):text('Ответ ещё не сохранён.'))));
}
export function applicationView(a) {
  return el('div',{},el('h3',{},a.businessName),text(a.industry+' · '+raw(a.businessAgeMonths)+' мес. работы'),text(money(a.requestedAmount)+' · '+raw(a.termMonths)+' мес.'),text('Цель: '+a.loanPurpose),text(a.businessDescription),text('Версия '+raw(a.dataVersion)));
}
export function analysisView(a,{compact=false}={}) {
  if (!a) return text('Выберите анализ.');
  const identity=el('details',{},el('summary',{},'О результате'),text('Версия '+raw(a.dataVersion)+' · подтверждение '+a.confirmationId),el('p',{class:'id'},'Анализ '+a.operationId));
  const root=el('div',{'data-analysis-status':a.status},badge(a.status));
  if(!compact)root.append(...[...identity.childNodes].slice(1));
  if(a.status==='RUNNING')root.append(text('Обработка продолжается. Обновление страницы не запускает AI.'));
  if(a.status==='FAILED')root.append(el('div',{class:'error-box'},'Техническая ошибка: '+(a.error?.code || 'неизвестная')+'. Рекомендация не сформирована. Можно явно повторить анализ новой командой.'));
  const terms=a.loanTerms ? el('details',{open:true},el('summary',{},'Сохранённые условия продукта'),text(a.loanTerms.productVersion),text('Ставка '+raw(a.loanTerms.annualRatePercent)+'% годовых · аннуитет · ежемесячно'),text('Алгоритм '+a.loanTerms.calculationVersion),text('Диапазон '+money(a.loanTerms.minAmount)+' — '+money(a.loanTerms.maxAmount)+' · '+raw(a.loanTerms.minTermMonths)+'–'+raw(a.loanTerms.maxTermMonths)+' мес.')) : null;
  if(a.report){ const r=a.report; root.append(el('h2',{'data-verdict':r.verdict},label(r.verdict)),text('Это предварительное мнение помощника, не решение банка'),text(r.summary),text(r.rationale));
    for(const [key,title] of [['positiveFactors','Положительные факторы'],['riskFactors','Риски'],['contradictions','Противоречия'],['missingInformation','Пробелы в сведениях'],['stopFactors','Стоп-факторы'],['limitations','Ограничения']])root.append(el('details',{open:true},el('summary',{},title),r[key].length?el('ul',{},r[key].map(f=>el('li',{},typeof f==='string'?f:el('div',{},text(f.text),el('small',{},'Данные: '+f.inputRefs.map(inputRef).join(', ')))))):text('Нет.')));
  }
  if(terms){if(compact){terms.removeAttribute('open');terms.querySelectorAll('p').forEach((p,i)=>{if(i===0||i===2){identity.append(p);}});}root.append(terms);}
  if(a.repaymentPlan){ const p=a.repaymentPlan;
    root.append(el('div',{class:'grid'},[['Обычный платёж',p.regularPayment],['Последний платёж',p.lastPayment],['Общие проценты',p.totalInterest],['Всего к возврату',p.totalRepayment]].map(([title,value])=>el('div',{},el('p',{class:'muted'},title),el('p',{class:'metric'},money(value))))),el('details',{open:true},el('summary',{},'Полный помесячный график'),el('div',{class:'table-wrap',tabindex:'0','aria-label':'Прокручиваемый график платежей'},el('table',{'aria-label':'График платежей'},el('thead',{},el('tr',{},['Месяц','Остаток до','Платёж','Проценты','Основной долг','Остаток после'].map(t=>el('th',{},t)))),el('tbody',{},p.schedule.map(s=>el('tr',{},el('td',{},raw(s.period)),['openingPrincipal','payment','interest','principalPart','closingPrincipal'].map(k=>el('td',{class:'money'},money(s[k]))))))))));
  }if(compact)root.append(identity);return root;
}
