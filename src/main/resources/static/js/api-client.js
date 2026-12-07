(function (root) {
  'use strict';

  function normalizeBaseUrl(url) {
    if (!url || typeof url !== 'string') {
      return '';
    }
    return url.trim().replace(/\/+$/, '');
  }

  function getConfiguredApiBase(win) {
    if (!win) {
      return '';
    }
    if (win.JOBSPHERE_CONFIG && typeof win.JOBSPHERE_CONFIG.apiBase === 'string') {
      return normalizeBaseUrl(win.JOBSPHERE_CONFIG.apiBase);
    }
    if (win.document && typeof win.document.querySelector === 'function') {
      const meta = win.document.querySelector('meta[name="jobsphere-api-base"]');
      if (meta && typeof meta.getAttribute === 'function') {
        return normalizeBaseUrl(meta.getAttribute('content'));
      }
    }
    return '';
  }

  function resolveApiBase(win) {
    const targetWin = win || (typeof window !== 'undefined' ? window : null);
    const configured = getConfiguredApiBase(targetWin);
    if (configured) {
      return configured;
    }
    const loc = targetWin && targetWin.location ? targetWin.location : null;
    if (!loc || loc.protocol === 'file:') {
      return 'http://localhost:8080/api';
    }
    return '/api';
  }

  function resolveWsBase(win, apiBase) {
    const targetWin = win || (typeof window !== 'undefined' ? window : null);
    const resolvedApi = apiBase || resolveApiBase(targetWin);
    if (/^https?:\/\//i.test(resolvedApi)) {
      const wsOrigin = resolvedApi.replace(/^http/i, 'ws').replace(/\/api\/?$/, '');
      return wsOrigin;
    }
    const loc = targetWin && targetWin.location ? targetWin.location : null;
    if (loc && loc.host) {
      const protocol = loc.protocol === 'https:' ? 'wss:' : 'ws:';
      return `${protocol}//${loc.host}`;
    }
    return 'ws://localhost:8080';
  }

  async function extractApiErrorMessage(res, fallbackMessage) {
    try {
      const payload = await res.clone().json();
      if (payload && typeof payload === 'object') {
        if (payload.fieldErrors && typeof payload.fieldErrors === 'object') {
          const entries = Object.entries(payload.fieldErrors)
            .map(([field, msg]) => `${field}: ${msg}`);
          if (entries.length > 0) {
            return entries.join('; ');
          }
        }
        if (payload.message) {
          return String(payload.message);
        }
        if (payload.error) {
          return String(payload.error);
        }
      }
    } catch (_) {
      try {
        const text = await res.clone().text();
        if (text && text.trim()) {
          return text.trim();
        }
      } catch (_) {
        // Ignore body parse errors and fall back to generic message
      }
    }
    return fallbackMessage;
  }

  function createApiClient(deps) {
    const {
      apiBase,
      fetchFn,
      getToken,
      onUnauthorized
    } = deps;

    const activeFetch = fetchFn || (typeof fetch === 'function' ? fetch.bind(globalThis) : null);

    return async function api(endpoint, options = {}) {
      if (!activeFetch) {
        throw new Error('Fetch implementation is unavailable');
      }
      const headers = Object.assign({}, options.headers || {});
      const token = typeof getToken === 'function' ? getToken() : null;
      if (token) {
        headers['Authorization'] = `Bearer ${token}`;
      }
      const isFormData = typeof FormData !== 'undefined' && options.body instanceof FormData;
      if (!isFormData && !headers['Content-Type']) {
        headers['Content-Type'] = 'application/json';
      }

      const res = await activeFetch(`${apiBase}${endpoint}`, Object.assign({}, options, { headers }));
      if (res && res.status === 401 && typeof onUnauthorized === 'function') {
        onUnauthorized();
      }
      return res;
    };
  }

  function resolveSafeDownloadTarget(rawUrl, baseOrigin) {
    if (typeof rawUrl !== 'string') {
      return { type: 'invalid', reason: 'Missing download URL' };
    }
    const trimmed = rawUrl.trim();
    if (!trimmed || /[\u0000-\u001F\u007F]/.test(trimmed)) {
      return { type: 'invalid', reason: 'Malformed download URL' };
    }

    let candidate = trimmed;
    if (candidate.includes('%2F') || candidate.includes('%3A') || candidate.includes('%2f') || candidate.includes('%3a')) {
      try {
        candidate = decodeURIComponent(candidate).trim();
      } catch (_) {
        return { type: 'invalid', reason: 'Invalid encoded URL' };
      }
    }

    const fallbackBase = (typeof baseOrigin === 'string' && /^https?:\/\//i.test(baseOrigin))
      ? baseOrigin
      : 'http://localhost:8080';

    let parsed;
    try {
      parsed = new URL(candidate, fallbackBase);
    } catch (_) {
      return { type: 'invalid', reason: 'Unparseable URL' };
    }

    if (parsed.protocol !== 'http:' && parsed.protocol !== 'https:') {
      return { type: 'invalid', reason: `Unsupported URL scheme: ${parsed.protocol}` };
    }

    const filesPrefixIdx = parsed.pathname.indexOf('/api/files/');
    if (filesPrefixIdx !== -1) {
      return {
        type: 'api',
        endpoint: parsed.pathname.substring(filesPrefixIdx + '/api'.length) + parsed.search
      };
    }

    return {
      type: 'external',
      url: parsed.href
    };
  }

  const api = {
    resolveApiBase,
    resolveWsBase,
    extractApiErrorMessage,
    createApiClient,
    resolveSafeDownloadTarget
  };

  if (typeof module !== 'undefined' && module.exports) {
    module.exports = api;
  }
  root.JobSphereApi = api;
})(typeof window !== 'undefined' ? window : globalThis);
