import http from 'k6/http';
import { check, fail, sleep } from 'k6';
import { Counter } from 'k6/metrics';

const base = __ENV.BASE_URL;
if (!/^http:\/\/127\.0\.0\.1:[0-9]+$/.test(base || '') || !__ENV.JWT_TOKEN)
    throw new Error('Isolated secured loopback server and JWT required');
const accepted = new Counter('accepted_requests');
const limited = new Counter('rate_limited_requests');
const unexpected = new Counter('unexpected_requests');
const recovered = new Counter('recovery_checks');
const params = {
    headers: { Authorization: 'Bearer ' + __ENV.JWT_TOKEN },
    redirects: 0, timeout: '10s', responseType: 'text',
    responseCallback: http.expectedStatuses(200, 429)
};

export const options = {
    scenarios: {
        overload: { executor: 'constant-arrival-rate', rate: 250, timeUnit: '1s',
            duration: '8s', preAllocatedVUs: 16, maxVUs: 16,
            gracefulStop: '10s', exec: 'overload' }
    },
    thresholds: {
        accepted_requests: ['count>0'],
        rate_limited_requests: ['count>0'],
        unexpected_requests: ['count==0'],
        dropped_iterations: ['count==0'],
        checks: ['rate==1'],
        http_req_failed: ['rate==0'],
        recovery_checks: ['count==5']
    },
    systemTags: ['status','method','name','scenario','expected_response','error_code']
};

function validList(r) {
    if (r.status !== 200) return false;
    try { return Array.isArray(r.json()) && r.json().length === 0; }
    catch (_) { return false; }
}

export function overload() {
    const response = http.get(base + '/api/v1/files?limit=1', params);
    const ok = validList(response);
    const throttled = response.status === 429 && response.headers['Retry-After'] === '1';
    accepted.add(ok ? 1 : 0);
    limited.add(throttled ? 1 : 0);
    unexpected.add(ok || throttled ? 0 : 1);
    check(response, { 'accepted or explicitly rate limited': () => ok || throttled });
}

export function teardown() {
    // No load during the drain; the token bucket can replenish.
    sleep(3);
    for (let i=0; i<5; i++) {
        const response = http.get(base + '/api/v1/files?limit=1', params);
        if (!check(response, { 'service recovered': validList }))
            fail('Recovery failed: HTTP ' + response.status);
        recovered.add(1);
        sleep(0.1);
    }
}
