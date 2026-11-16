// Drafts are convenience only. A command's durable immutable snapshot lives elsewhere.
const storage = key => localStorage;
const draftKey = key => 'bla.draft.v2.'+key;
const object = value => value!==null&&typeof value==='object'&&!Array.isArray(value);
const version = value => typeof value==='string'&&/^[1-9]\d{0,9}$/.test(value)&&(value.length<10||value<='2147483647');
const uuid = value => typeof value==='string'&&/^[\da-f]{8}-[\da-f]{4}-[\da-f]{4}-[\da-f]{4}-[\da-f]{12}$/i.test(value);
const formFields=['businessName','industry','businessAgeMonths','requestedAmount','termMonths','loanPurpose','businessDescription'];
function oldForm(value,editing) {
  return object(value)&&Object.keys(value).length===8&&formFields.every(name=>typeof value[name]==='string')&&
    (editing?version(value.expectedDataVersion):value.expectedDataVersion===null);
}
// Only the four known BASE entrepreneur formats, bound by caller-supplied server
// context. No key enumeration, version guessing, command migration or old deletion.
function legacyDraft(key,scope) {
  if(key.startsWith('manager.')&&scope?.kind==='manager'&&uuid(scope.report)&&key==='manager.'+scope.report){
    const old=JSON.parse(sessionStorage.getItem('bla.draft.'+key)||'null');
    if(!object(old)||Object.keys(old).length!==2||typeof old.comment!=='string'||!['NEW','IN_PROGRESS','CLOSED'].includes(old.expectedReviewStatus))return null;
    const value={...old,app:scope.app,report:scope.report,version:scope.version};
    writeDraft(key,value);
    return value;
  }
  if(!scope)return null;
  let oldKey,valid;
  if(scope.kind==='new'&&key==='new'){oldKey='new';valid=v=>oldForm(v,false);}
  else if(uuid(scope.app)&&version(scope.version)){
    if(scope.kind==='application'&&key==='application.'+scope.app+'.'+scope.version){
      oldKey='application.'+scope.app;valid=v=>oldForm(v,true)&&v.expectedDataVersion===scope.version;
    }else if(uuid(scope.attempt)){
      if(scope.kind==='answer'&&/^[1-5]$/.test(scope.round)&&key==='answer.'+scope.app+'.'+scope.version+'.'+scope.attempt+'.'+scope.round){
        oldKey='answer.'+scope.attempt+'.'+scope.round;valid=v=>object(v)&&Object.keys(v).length===1&&typeof v.answer==='string';
      }else if(scope.kind==='facts'&&key==='facts.'+scope.app+'.'+scope.version+'.'+scope.attempt){
        oldKey='facts.'+scope.attempt;
        valid=v=>object(v)&&Object.keys(v).length===4&&['monthlyRevenue','operatingExpenses','existingObligationPayments','repaymentSource'].every(name=>{
          const f=v[name],states=['KNOWN','UNKNOWN','CONFLICT',...(['existingObligationPayments','repaymentSource'].includes(name)?['NONE']:[])];
          return object(f)&&Object.keys(f).length===5&&states.includes(f.state)&&typeof f.value==='string'&&typeof f.conflictDescription==='string'&&
            (name==='repaymentSource'?f.period===null:['MONTH','YEAR'].includes(f.period))&&Array.isArray(f.selected)&&
            f.selected.every(i=>Number.isInteger(i)&&i>=0&&i<scope.counts?.[name])&&new Set(f.selected).size===f.selected.length;
        });
      }
    }
  }
  if(!oldKey)return null;
  const text=sessionStorage.getItem('bla.draft.'+oldKey);
  if(text===null)return null;
  const value=JSON.parse(text);
  if(!valid(value))return null;
  writeDraft(key,value); // Failure is not reported as success; keep source and DOM input.
  return value;
}
export function readDraft(key,scope=null) {
  try {
    const saved=storage(key).getItem(draftKey(key));
    // Even an explicit empty/null new value takes priority over legacy data.
    return saved!==null?JSON.parse(saved):legacyDraft(key,scope);
  }catch{return null;}
}
export function applicationDraftVersion(id,currentVersion) {
  const selected=readDraft('editing.'+id)?.version;
  if(selected)return selected;
  try{
    if(!uuid(id)||storage('application').getItem(draftKey('application.'+id+'.'+currentVersion))!==null)return currentVersion;
    const old=JSON.parse(sessionStorage.getItem('bla.draft.application.'+id)||'null');
    if(!oldForm(old,true))return currentVersion;
    const scoped=localStorage.getItem(draftKey('application.'+id+'.'+old.expectedDataVersion));
    return scoped!==null&&JSON.parse(scoped)===null?currentVersion:old.expectedDataVersion;
  }catch{return currentVersion;}
}
export function writeDraft(key, data) {
  try { storage(key).setItem(draftKey(key),JSON.stringify(data)); return true; }
  catch { return false; } // Never claim persistence; the visible form retains input.
}
export function clearDraft(key, snapshot) {
  try { if(snapshot === undefined || JSON.stringify(readDraft(key)) === snapshot){
    storage(key).setItem(draftKey(key),'null'); // Explicit clear must not resurrect retained BASE session text.
    return true;
  } } catch { /* Keep input on storage failure. */ }
  return false;
}
export function readSelection(id) { return readDraft('selection.'+id); }
export function saveSelection(id, selection) { writeDraft('selection.'+id,selection); }
export function remember(id) {
  const ids=knownIds();
  localStorage.setItem('bla.history.v1',JSON.stringify([id,...ids.filter(v=>v!==id)].slice(0,50)));
}
export function knownIds() {
  try { return JSON.parse(localStorage.getItem('bla.history.v1') || '[]').filter(v=>typeof v==='string' && /^[\da-f-]{36}$/i.test(v)); } catch { return []; }
}
export const values = form => Object.fromEntries(new FormData(form));
