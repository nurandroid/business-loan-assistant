// Every API number stays a LosslessNumber, including nested evidence values.
const json = globalThis.LosslessJSON;
export const parse = text => json.parse(text);
export const stringify = value => json.stringify(value);
export const clone = value => parse(stringify(value));
export const raw = value => value == null ? '' : String(value);
export function integer(value) {
  const text = raw(value);
  if (!/^\d+$/.test(text)) throw new Error('Ожидается целое число.');
  const n = Number(text);
  if (!Number.isSafeInteger(n) || n > 2147483647) throw new Error('Целое число вне допустимого диапазона.');
  return n;
}
export function decimal(text) {
  // The library validates numeric text without converting its value to Number.
  // Retain exponent notation too when it was returned by the server.
  if (!json.isNumber(text) || text.startsWith('-')) throw new Error('Введите неотрицательное число с точкой, без разделителей разрядов.');
  return new json.LosslessNumber(text);
}
export class ApiError extends Error {
  constructor(status, body) { super(body?.message || 'Не удалось выполнить запрос.'); this.status = status; this.body = body; }
}
export async function request(method, url, body, key) {
  if (!url.startsWith('/api/')) throw new Error('Недопустимый адрес API.');
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), 35000);
  try {
    const response = await fetch(url, {method, signal: controller.signal,
      headers: {...(body == null ? {} : {'Content-Type':'application/json'}), ...(key ? {'Idempotency-Key':key} : {})},
      ...(body == null ? {} : {body})});
    const data = parse(await response.text());
    if (!response.ok) throw new ApiError(response.status, data);
    return {data, status:response.status, location:response.headers.get('Location')};
  } finally { clearTimeout(timer); }
}
export const get = async url => (await request('GET', url)).data;
export const managerMaterials = (id, analysisId) => get('/api/manager/applications/'+encodeURIComponent(id)+'/reviews/'+encodeURIComponent(analysisId));
