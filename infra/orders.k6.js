import http from 'k6/http';
import { check, fail } from 'k6';
import exec from 'k6/execution';

const base = 'http://127.0.0.1:8080';
export const options = {
  scenarios: { orders: { executor: 'shared-iterations', vus: 5, iterations: 50, maxDuration: '90s' } },
  thresholds: { checks: ['rate==1'], http_req_failed: ['rate==0'] }
};

export function setup() {
  const csrf = http.get(base + '/auth/csrf').json('token');
  const login = http.post(base + '/auth/demo/BUYER', '', {headers: {'X-XSRF-TOKEN': csrf}});
  if (login.status !== 200) fail('Enable demo on the local stack');
  const token = login.json('accessToken');
  const headers = {Authorization: 'Bearer ' + token};
  const sellerId = http.get(base + '/distributors', {headers}).json()[0].id;
  return {headers, sellerId, run: Date.now()};
}

export default function(data) {
  const key = data.run + '-' + exec.scenario.iterationInTest;
  const headers = {...data.headers, 'Idempotency-Key': key, 'Content-Type': 'application/json'};
  const body = {sellerId: data.sellerId, lines: [{productId:'facade00-0000-4000-8000-000000000001',units:1}]};
  const response = http.post(base + '/orders', JSON.stringify(body), {headers});
  if (!check(response, {reserved: r => r.status === 200 && r.json('state') === 'RESERVED'})) return;
  headers['Idempotency-Key'] = key + '-cancel';
  const cancel = http.post(base + '/orders/' + response.json('id') + '/cancel', '', {
    headers, tags: {name: 'cancel'}
  });
  check(cancel, {cancelled: r => r.status === 200 && r.json('state') === 'CANCELLED'});
}
