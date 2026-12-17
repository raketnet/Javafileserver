import http from 'k6/http';
import { check, fail } from 'k6';
import { Trend } from 'k6/metrics';

const base = __ENV.BASE_URL;
if (!/^http:\/\/127\.0\.0\.1:[0-9]+$/.test(base || ''))
    throw new Error('Isolated loopback benchmark required');
const offset = Number(__ENV.PAGE_OFFSET);
if (!Number.isInteger(offset) || offset < 1 || offset > 500000)
    throw new Error('Invalid benchmark offset');
const offsetTime = new Trend('offset_duration', true);
const cursorTime = new Trend('cursor_duration', true);
const api = base + '/api/v1/files';
export const options = {
    vus: 1, iterations: 100,
    thresholds: { checks: ['rate==1'], http_req_failed: ['rate==0'],
        iterations: ['count==100'] },
    summaryTrendStats: ['avg','med','p(95)','p(99)','max']
};

function get(path) {
    const r = http.get(api + path, { redirects: 0, timeout: '30s' });
    if (!check(r, { 'HTTP 200': x => x.status === 200 })) fail('HTTP ' + r.status);
    return r;
}

// JSON object member order has no semantic meaning. Preserve array order and
// compare every field recursively, including values and field presence.
function canonical(value) {
    if (Array.isArray(value)) return value.map(canonical);
    if (value !== null && typeof value === 'object') {
        const result = {};
        for (const key of Object.keys(value).sort()) result[key] = canonical(value[key]);
        return result;
    }
    return value;
}

function equalPage(a, b) {
    return JSON.stringify(canonical(a)) === JSON.stringify(canonical(b));
}

export function setup() {
    if (!equalPage([{id:'a', size:1}], [{size:1, id:'a'}]) ||
        equalPage([{id:'a', size:1}], [{id:'a', size:2}]) ||
        equalPage([{id:'a'},{id:'b'}], [{id:'b'},{id:'a'}]) ||
        equalPage([{id:'a', size:1}], [{id:'a'}]))
        fail('Page comparator self-test failed');
    // Obtain a real server-issued cursor by traversing pages outside timing.
    let cursor = null;
    let remaining = offset;
    let lastId;
    while (remaining > 0) {
        const limit = Math.min(100, remaining);
        const page = get('/page?limit=' + limit + (cursor ? '&cursor=' + cursor : '')).json();
        if (page.files.length !== limit || !page.nextCursor) fail('Incomplete cursor traversal');
        lastId = page.files[page.files.length - 1].id;
        cursor = page.nextCursor;
        remaining -= limit;
    }
    const previous = get('?limit=1&offset=' + (offset-1)).json();
    if (previous.length !== 1 || previous[0].id !== lastId)
        fail('Cursor traversal differs from OFFSET at preceding record');
    const expected = get('?limit=20&offset=' + offset).json();
    if (expected.length !== 20) fail('Incomplete fixture');
    const actual = get('/page?limit=20&cursor=' + cursor).json().files;
    if (!equalPage(actual, expected)) fail('Page mismatch: first differing index ' + expected.findIndex((x,i)=>!equalPage(x,actual[i])) + '; expected count ' + expected.length + '; actual count ' + actual.length);
    return { cursor, expected };
}

export default function(state) {
    // Alternate request order to reduce systematic warm-up bias.
    const offsetRead = () => {
        const r = get('?limit=20&offset=' + offset);
        offsetTime.add(r.timings.duration);
        if (!check(r, { 'offset identity': x => equalPage(x.json(), state.expected) }))
            fail('Offset page changed');
    };
    const cursorRead = () => {
        const r = get('/page?limit=20&cursor=' + state.cursor);
        cursorTime.add(r.timings.duration);
        if (!check(r, { 'cursor identity': x => equalPage(x.json().files, state.expected) }))
            fail('Cursor page changed');
    };
    if (__ITER % 2 === 0) { offsetRead(); cursorRead(); }
    else { cursorRead(); offsetRead(); }
}
