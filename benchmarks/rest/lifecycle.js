import http from 'k6/http';
import { check, fail } from 'k6';
import crypto from 'k6/crypto';
import { Counter, Trend } from 'k6/metrics';
import { sleep } from 'k6';

const base = __ENV.BASE_URL || 'http://127.0.0.1:7070';
if (!/^http:\/\/127\.0\.0\.1:[0-9]+$/.test(base)) {
    throw new Error('Use an isolated loopback benchmark server');
}
const bytes = Number(__ENV.FILE_BYTES || 4096);
const vus = Number(__ENV.VUS || 1);
const iterations = Number(__ENV.ITERATIONS || 10);
if (![4096,1048576,10485760,26214400].includes(bytes) ||
    !Number.isInteger(vus) || vus < 1 || vus > 100 ||
    !Number.isInteger(iterations) || iterations < 1 || iterations > 10000) {
    throw new Error('Invalid bounded benchmark configuration');
}
const duplicatePercent = Number(__ENV.DUPLICATE_PERCENT || 0);
if (![0,50,100].includes(duplicatePercent) || (duplicatePercent === 50 && iterations % 2 !== 0)) {
    throw new Error('Use 0, 50 or 100 percent duplicates; 50 requires even iterations');
}
const completed = new Counter('completed_lifecycles');
const pace = Number(__ENV.REQUEST_PACE_SECONDS || 0);
if (!Number.isFinite(pace) || pace < 0 || pace > 10) throw new Error('Invalid request pacing');
const operations = {};
for (const name of ['upload','metadata','download','list','delete','deleted_metadata']) {
    operations[name] = new Trend(name + '_duration', true);
}
function measured(name, request) {
    if (pace > 0) sleep(pace);
    const response = request();
    operations[name].add(response.timings.duration);
    return response;
}
export const options = {
    scenarios: { lifecycle: { executor: 'per-vu-iterations', vus, iterations,
        maxDuration: '20m' } },
    discardResponseBodies: true,
    thresholds: {
        checks: ['rate==1'],
        http_req_failed: ['rate==0'],
        completed_lifecycles: ['count==' + (vus * iterations)]
    },
    summaryTrendStats: ['avg','med','p(95)','p(99)','max'],
    systemTags: ['status','method','name','scenario','expected_response','error_code'],
};
const headers = __ENV.JWT_TOKEN ? { Authorization: 'Bearer ' + __ENV.JWT_TOKEN } : {};
const api = base + '/api/v1/files';
function params(name, type='text') {
    return { headers, tags: { name }, responseType: type, redirects: 0, timeout: '60s' };
}
function requireCheck(response, name, predicate) {
    if (!check(response, { [name]: predicate })) fail(name + ': HTTP ' + response.status + ', error_code=' + (response.error_code || 0));
}

function fixture(duplicate) {
    const data = new Uint8Array(bytes);
    for (let i=0; i<bytes; i++) data[i] = (i * 31 + 17) & 255;
    const view = new DataView(data.buffer);
    view.setUint32(0, duplicate ? 0 : __VU);
    view.setUint32(4, duplicate ? 0 : __ITER);
    return data.buffer;
}

export function setup() {
    if (duplicatePercent === 0) return {};
    // Hold a reference throughout the workload so GC cannot remove the shared content.
    const content = fixture(true);
    const response = http.post(api, { file: http.file(content, 'seed.bin', 'application/octet-stream') }, params('seed'));
    requireCheck(response, 'seed created', r => r.status === 201);
    const record = response.json();
    if (typeof record.id !== 'string' || !/^[0-9a-f-]{36}$/i.test(record.id)) fail('invalid seed id');
    return { seed: record.id };
}

export function teardown(state) {
    if (state.seed) {
        const response = http.del(api + '/' + state.seed, null, params('seed_delete'));
        requireCheck(response, 'seed deleted', r => r.status === 204);
    }
}

export default function () {
    const duplicate = duplicatePercent === 100 || (duplicatePercent === 50 && __ITER % 2 === 0);
    const data = fixture(duplicate);
    const digest = crypto.sha256(data, 'hex');
    let id;
    try {
        const upload = measured('upload', () => http.post(api, { file: http.file(data, 'fixture.bin', 'application/octet-stream') }, params('upload')));
        requireCheck(upload, 'upload 201', r => r.status === 201);
        const record = upload.json();
        if (typeof record.id !== 'string' || !/^[0-9a-f-]{36}$/i.test(record.id)) fail('invalid file id');
        id = record.id;
        requireCheck(upload, 'upload metadata and location', r =>
            record.size === bytes && record.checksum === digest &&
            r.headers.Location === '/api/v1/files/' + id);
        const metadata = measured('metadata', () => http.get(api + '/' + id + '/metadata', params('metadata')));
        requireCheck(metadata, 'metadata matches', r => {
            if (r.status !== 200) return false;
            const m = r.json();
            return m.id === id && m.size === bytes && m.checksum === digest;
        });
        const download = measured('download', () => http.get(api + '/' + id, params('download', 'binary')));
        requireCheck(download, 'download checksum matches', r =>
            r.status === 200 && r.body.byteLength === bytes && crypto.sha256(r.body,'hex') === digest);
        const listing = measured('list', () => http.get(api + '?limit=20&offset=0', params('list')));
        requireCheck(listing, 'bounded list', r => r.status === 200 &&
            Array.isArray(r.json()) && r.json().length <= 20);
        const deleted = measured('delete', () => http.del(api + '/' + id, null, params('delete')));
        requireCheck(deleted, 'delete 204', r => r.status === 204);
        id = undefined;
        const missing = measured('deleted_metadata', () => http.get(api + '/' + record.id + '/metadata',
            { ...params('deleted_metadata'), responseCallback: http.expectedStatuses(404) }));
        requireCheck(missing, 'deleted file absent', r => r.status === 404);
        completed.add(1);
    } finally {
        if (id) http.del(api + '/' + id, null, params('cleanup'));
    }
}
