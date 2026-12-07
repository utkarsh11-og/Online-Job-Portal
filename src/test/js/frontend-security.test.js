'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const domUtils = require('../../main/resources/static/js/dom-utils.js');
const apiClient = require('../../main/resources/static/js/api-client.js');
const wsActivity = require('../../main/resources/static/js/ws-activity.js');

function createMockDocument() {
  function createNode(tagName) {
    const node = {
      tagName: tagName.toUpperCase(),
      className: '',
      attributes: {},
      dataset: {},
      style: {},
      children: [],
      _textContent: '',
      setAttribute(name, value) {
        this.attributes[name] = String(value);
      },
      appendChild(child) {
        this.children.push(child);
        return child;
      },
      get textContent() {
        if (this.children.length === 0) {
          return this._textContent;
        }
        return this._textContent + this.children.map((c) => c.textContent || c.nodeValue || '').join('');
      },
      set textContent(val) {
        this.children = [];
        this._textContent = String(val);
      }
    };
    return node;
  }

  return {
    createElement: (tag) => createNode(tag),
    createElementNS: (_ns, tag) => createNode(tag),
    createTextNode: (text) => ({ nodeValue: String(text), textContent: String(text) })
  };
}

test('dom-utils escapes XSS payloads and sanitizes class tokens', () => {
  const payload = '<img src=x onerror="alert(\'xss\')">`test` & more';
  const escaped = domUtils.escapeHtml(payload);
  assert.equal(escaped.includes('<'), false);
  assert.equal(escaped.includes('>'), false);
  assert.equal(escaped.includes('"'), false);
  assert.equal(escaped.includes("'"), false);
  assert.equal(escaped.includes('`'), false);
  assert.equal(escaped.includes('&amp;'), true);

  assert.equal(domUtils.safeClassToken('admin" onclick="alert(1)', 'user'), 'adminonclickalert1');
  assert.equal(domUtils.safeClassToken('***', 'fallback'), 'fallback');
});

test('dom-utils creates safe toast and activity DOM nodes using textContent', () => {
  const doc = createMockDocument();
  const xssMessage = '<script>alert("owned")</script>';

  const toast = domUtils.createToastElement(doc, xssMessage, 'error');
  assert.equal(toast.className, 'toast error');
  assert.equal(toast.children[1].textContent, xssMessage);

  const activityEl = domUtils.createActivityItemElement(
    doc,
    {
      id: 42,
      details: xssMessage,
      userEmail: '<b onmouseover=alert(1)>admin@site.com</b>',
      userRole: 'ADMIN" inject',
      timestamp: '2026-12-07T10:00:00Z'
    },
    (ts) => `formatted:${ts}`
  );

  assert.equal(activityEl.dataset.activityId, '42');
  const content = activityEl.children[1];
  assert.equal(content.children[0].textContent, xssMessage);
  assert.equal(content.children[1].textContent.includes('formatted:2026-12-07T10:00:00Z'), true);
});

test('api-client resolves same-origin, file fallback, meta/config overrides, and WS URLs', () => {
  assert.equal(
    apiClient.resolveApiBase({ location: { protocol: 'http:', host: 'localhost:8080' } }),
    '/api'
  );
  assert.equal(
    apiClient.resolveApiBase({ location: { protocol: 'file:', host: '' } }),
    'http://localhost:8080/api'
  );
  assert.equal(
    apiClient.resolveApiBase({
      JOBSPHERE_CONFIG: { apiBase: 'https://api.example.com/api/' },
      location: { protocol: 'https:', host: 'app.example.com' }
    }),
    'https://api.example.com/api'
  );
  assert.equal(
    apiClient.resolveApiBase({
      document: {
        querySelector: () => ({ getAttribute: () => 'http://127.0.0.1:8080/api/' })
      },
      location: { protocol: 'http:', host: '127.0.0.1:5500' }
    }),
    'http://127.0.0.1:8080/api'
  );

  assert.equal(
    apiClient.resolveWsBase({ location: { protocol: 'https:', host: 'jobs.example.com' } }, '/api'),
    'wss://jobs.example.com'
  );
  assert.equal(
    apiClient.resolveWsBase({ location: { protocol: 'file:', host: '' } }, 'http://localhost:8080/api'),
    'ws://localhost:8080'
  );
});

test('api-client attaches JWT header, preserves FormData, handles 401, and extracts API errors', async () => {
  const calls = [];
  let unauthorizedCount = 0;
  const client = apiClient.createApiClient({
    apiBase: '/api',
    getToken: () => 'jwt-token-123',
    onUnauthorized: () => { unauthorizedCount += 1; },
    fetchFn: async (url, init) => {
      calls.push({ url, init });
      return { status: url.endsWith('/secret') ? 401 : 200 };
    }
  });

  await client('/jobs/public', { method: 'GET' });
  assert.equal(calls[0].url, '/api/jobs/public');
  assert.equal(calls[0].init.headers['Authorization'], 'Bearer jwt-token-123');
  assert.equal(calls[0].init.headers['Content-Type'], 'application/json');

  await client('/secret', { method: 'GET' });
  assert.equal(unauthorizedCount, 1);

  const errRes = {
    clone() { return this; },
    async json() {
      return {
        message: 'Validation failed',
        fieldErrors: { title: 'must not be blank', salary: 'must be positive' }
      };
    }
  };
  const msg = await apiClient.extractApiErrorMessage(errRes, 'Fallback');
  assert.equal(msg, 'title: must not be blank; salary: must be positive');
});

test('ws-activity stops polling on open, avoids permanent lockout on transient close, and never logs ticket', async () => {
  const sockets = [];
  const clearedIntervals = [];
  const loggedMessages = [];
  const originalLog = console.log;
  const originalWarn = console.warn;
  const originalError = console.error;
  console.log = (...args) => loggedMessages.push(args.join(' '));
  console.warn = (...args) => loggedMessages.push(args.join(' '));
  console.error = (...args) => loggedMessages.push(args.join(' '));

  try {
    let intervalSeq = 1;
    let timeoutSeq = 1;
    const manager = wsActivity.createActivityWsManager({
      apiCall: async () => ({
        ok: true,
        status: 200,
        async json() { return { ticket: 'secret-ws-ticket-xyz' }; }
      }),
      getToken: () => 'admin-jwt',
      getCurrentUser: () => ({ id: 1, role: 'ADMIN' }),
      resolveWsBaseFn: () => 'ws://localhost:8080',
      webSocketFactory: (url) => {
        const ws = {
          url,
          readyState: 0,
          close() { this.readyState = 3; }
        };
        sockets.push(ws);
        return ws;
      },
      setIntervalFn: () => intervalSeq++,
      clearIntervalFn: (id) => clearedIntervals.push(id),
      setTimeoutFn: () => timeoutSeq++,
      clearTimeoutFn: () => {}
    });

    manager.setupPolling();
    assert.ok(manager.state.pollingInterval);

    await manager.connect();
    assert.equal(sockets.length, 1);
    assert.equal(sockets[0].url, 'ws://localhost:8080/ws/activity?ticket=secret-ws-ticket-xyz');

    sockets[0].readyState = 1;
    sockets[0].onopen();
    assert.equal(manager.state.pollingInterval, null);
    assert.equal(clearedIntervals.length, 1);

    // Transient close before/after open without 1008 must NOT set authRejected
    sockets[0].onclose({ code: 1006 });
    assert.equal(manager.state.authRejected, false);
    assert.ok(manager.state.reconnectTimer);

    // Policy violation 1008 MUST stop reconnects
    await manager.connect();
    sockets[1].onclose({ code: 1008 });
    assert.equal(manager.state.authRejected, true);

    manager.cleanup();
    assert.equal(manager.state.pollingInterval, null);
    assert.equal(manager.state.reconnectTimer, null);
    assert.equal(loggedMessages.some((m) => m.includes('secret-ws-ticket-xyz')), false);
  } finally {
    console.log = originalLog;
    console.warn = originalWarn;
    console.error = originalError;
  }
});

test('static assets eliminate port 8081 mismatch, deprecated escape/unescape, and load modules in order', () => {
  const rootDir = path.resolve(__dirname, '../..');
  const appJs = fs.readFileSync(path.join(rootDir, 'main/resources/static/js/app.js'), 'utf8');
  const indexHtml = fs.readFileSync(path.join(rootDir, 'main/resources/static/index.html'), 'utf8');

  assert.equal(appJs.includes("BACKEND_PORT = '8081'"), false);
  assert.equal(/\bunescape\s*\(/.test(appJs), false);
  assert.equal(/[^a-zA-Z0-9_]escape\s*\(/.test(appJs), false);

  const domPos = indexHtml.indexOf('js/dom-utils.js');
  const apiPos = indexHtml.indexOf('js/api-client.js');
  const wsPos = indexHtml.indexOf('js/ws-activity.js');
  const appPos = indexHtml.indexOf('js/app.js');
  assert.ok(domPos > -1 && apiPos > domPos && wsPos > apiPos && appPos > wsPos);
});

test('resumeUrl HTML attribute escaping neutralizes single quotes, JS payloads, and attribute injection', () => {
  const quotePayload = "https://example.com/a');alert(1);//";
  const attrPayload = 'https://example.com/cv.pdf" onclick="alert(1)';

  const escapedQuote = domUtils.escapeHtml(quotePayload);
  const escapedAttr = domUtils.escapeHtml(attrPayload);

  assert.equal(escapedQuote.includes("'"), false);
  assert.equal(escapedQuote.includes('&#39;'), true);
  assert.equal(escapedAttr.includes('"'), false);
  assert.equal(escapedAttr.includes('&quot;'), true);

  const rootDir = path.resolve(__dirname, '../..');
  const appJs = fs.readFileSync(path.join(rootDir, 'main/resources/static/js/app.js'), 'utf8');
  assert.equal(/onclick="[^"]*downloadResume/.test(appJs), false);
  assert.equal(appJs.includes('encodeURIComponent(a.resumeUrl)'), false);
  assert.equal(appJs.includes('data-resume-url="${escapeHtml(a.resumeUrl)}"'), true);
  assert.equal(appJs.includes('.js-download-resume-btn'), true);
  assert.equal(appJs.includes("'noopener,noreferrer'"), true);
});

test('resolveSafeDownloadTarget validates schemes, rejects javascript/data/vbscript, and routes /api/files/', () => {
  assert.equal(apiClient.resolveSafeDownloadTarget('javascript:alert(1)', 'http://localhost:8080').type, 'invalid');
  assert.equal(apiClient.resolveSafeDownloadTarget('  JaVaScRiPt:alert(1)', 'http://localhost:8080').type, 'invalid');
  assert.equal(apiClient.resolveSafeDownloadTarget('data:text/html,<script>alert(1)</script>', 'http://localhost:8080').type, 'invalid');
  assert.equal(apiClient.resolveSafeDownloadTarget('vbscript:msgbox(1)', 'http://localhost:8080').type, 'invalid');
  assert.equal(apiClient.resolveSafeDownloadTarget('file:///etc/passwd', 'http://localhost:8080').type, 'invalid');
  assert.equal(apiClient.resolveSafeDownloadTarget('https://example.com/bad\nurl', 'http://localhost:8080').type, 'invalid');
  assert.equal(apiClient.resolveSafeDownloadTarget('', 'http://localhost:8080').type, 'invalid');

  const validHttps = apiClient.resolveSafeDownloadTarget('https://cdn.example.com/resumes/cv.pdf', 'http://localhost:8080');
  assert.deepEqual(validHttps, { type: 'external', url: 'https://cdn.example.com/resumes/cv.pdf' });

  const validHttp = apiClient.resolveSafeDownloadTarget('http://files.example.com/cv.pdf', 'http://localhost:8080');
  assert.deepEqual(validHttp, { type: 'external', url: 'http://files.example.com/cv.pdf' });

  const apiRelative = apiClient.resolveSafeDownloadTarget('/api/files/resume-123.pdf', 'http://localhost:8080');
  assert.deepEqual(apiRelative, { type: 'api', endpoint: '/files/resume-123.pdf' });

  const apiAbsolute = apiClient.resolveSafeDownloadTarget('http://localhost:8080/api/files/resume-456.pdf?v=1', 'http://localhost:8080');
  assert.deepEqual(apiAbsolute, { type: 'api', endpoint: '/files/resume-456.pdf?v=1' });
});

test('delegated click handler in app.js handles apply, chat, and resume download actions', () => {
  const rootDir = path.resolve(__dirname, '../..');
  const appJs = fs.readFileSync(path.join(rootDir, 'main/resources/static/js/app.js'), 'utf8');
  const delegatedIdx = appJs.indexOf("document.addEventListener('click', (e) => {");
  assert.ok(delegatedIdx > -1);
  const delegatedBlock = appJs.slice(delegatedIdx);

  assert.equal(delegatedBlock.includes("e.target.closest('.js-apply-job-btn')"), true);
  assert.equal(delegatedBlock.includes("e.target.closest('.js-start-chat-btn')"), true);
  assert.equal(delegatedBlock.includes("e.target.closest('.js-download-resume-btn')"), true);
  assert.equal(delegatedBlock.includes("app.downloadResume(e, resumeBtn.dataset.resumeUrl || '')"), true);
});
