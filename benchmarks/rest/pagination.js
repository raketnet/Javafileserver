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

export function setup() {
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
    if (JSON.stringify(actual) !== JSON.stringify(expected)) fail('Page mismatch: expected IDs ' + expected.map(x=>x.id).join(',') + '; actual IDs ' + actual.map(x=>x.id).join(','));
    return { cursor, expected };
}

export default function(state) {
    // Alternate request order to reduce systematic warm-up bias.
    const offsetRead = () => {
        const r = get('?limit=20&offset=' + offset);
        offsetTime.add(r.timings.duration);
        if (!check(r, { 'offset identity': x => JSON.stringify(x.json()) === JSON.stringify(state.expected) }))
            fail('Offset page changed');
    };
    const cursorRead = () => {
        const r = get('/page?limit=20&cursor=' + state.cursor);
        cursorTime.add(r.timings.duration);
        if (!check(r, { 'cursor identity': x => JSON.stringify(x.json().files) === JSON.stringify(state.expected) }))
            fail('Cursor page changed');
    };
    if (__ITER % 2 === 0) { offsetRead(); cursorRead(); }
    else { cursorRead(); offsetRead(); }
}
