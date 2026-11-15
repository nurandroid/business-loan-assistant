import {request, stringify, ApiError} from './api.js';
const STORAGE = 'bla.commands.v1';
const busy = new Set();
function uuid() {
  if (crypto.randomUUID) return crypto.randomUUID();
  // Docker's HTTP test hostname is not a secure context; getRandomValues remains
  // available there. Use cryptographic UUID v4 bytes, never Math.random().
  const bytes=crypto.getRandomValues(new Uint8Array(16));
  bytes[6]=(bytes[6]&15)|64;bytes[8]=(bytes[8]&63)|128;
  const hex=[...bytes].map(b=>b.toString(16).padStart(2,'0')).join('');
  return [hex.slice(0,8),hex.slice(8,12),hex.slice(12,16),hex.slice(16,20),hex.slice(20)].join('-');
}
export function commands() {
  let list;
  try { const saved=localStorage.getItem(STORAGE);list=saved?JSON.parse(saved):[]; }
  catch { throw new Error('Не удалось прочитать журнал запросов в браузере. Отправка остановлена. Разрешите хранение данных для этого сайта.'); }
  if (!Array.isArray(list)) throw new Error('Журнал запросов повреждён. Отправка остановлена.');
  return list;
}
function save(command) {
  const list = commands().filter(c => c.key !== command.key);
  list.push(command);
  // Never discard an unresolved command, regardless of its age.
  const terminal = list.filter(c => c.state === 'done' || c.state === 'rejected').slice(-30);
  localStorage.setItem(STORAGE, JSON.stringify([...list.filter(c => c.state !== 'done' && c.state !== 'rejected'), ...terminal]));
}
export function pending() { return commands().filter(c => c.state !== 'done' && c.state !== 'rejected'); }
export function isBusy(key) { return busy.has(key); }
export async function execute({method='POST', url, body, context}) {
  // A pending snapshot wins over the live form. The UI exposes its exact replay separately.
  if (pending().some(c => c.context.slot === context.slot)) throw new Error('У этой команды неизвестный результат. Используйте сохранённый повтор вверху страницы.');
  const command = {method, url, body:stringify(body), key:uuid(), context, state:'pending', createdAt:new Date().toISOString()};
  try { save(command); } catch { throw new Error('Не удалось сохранить запрос в браузере. Запрос не отправлен. Разрешите хранение данных в браузере и повторите.'); }
  return replay(command.key);
}
export async function replay(key) {
  if (busy.has(key)) throw new Error('Этот запрос уже отправляется.');
  const command = commands().find(c => c.key === key);
  if (!command) throw new Error('Сохранённый запрос не найден.');
  busy.add(key);
  try {
    const result = await request(command.method, command.url, command.body, command.key);
    command.location = result.location;
    command.operationId = result.data.operationId || result.data.operations?.find(o=>o.status==='RUNNING')?.operationId;
    command.state = result.status === 202 ? 'running' : 'done';
    // Persist linkage before notifying the screen. A storage failure remains uncertain.
    save(command);
    return {...result, context:command.context, key};
  } catch (error) {
    command.state = error instanceof ApiError && [400,404,409,415].includes(error.status) && error.body?.code && error.body.code !== 'OPERATION_IN_PROGRESS' ? 'rejected' : 'pending';
    try { save(command); } catch { /* The original pre-send snapshot is still the recovery source. */ }
    throw error;
  } finally { busy.delete(key); }
}
export function observed(key, data) {
  const c = commands().find(c => c.key === key);
  const status=data.status || data.operations?.find(o=>o.operationId===c?.operationId)?.status;
  if (c && status && status !== 'RUNNING') { c.state = 'done'; save(c); return true; }
  return false;
}
