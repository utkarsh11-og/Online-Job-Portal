(function (root) {
  'use strict';

  function createActivityWsManager(options) {
    const {
      apiCall,
      getToken,
      getCurrentUser,
      resolveWsBaseFn,
      onActivity,
      onPollTick,
      webSocketFactory,
      setTimeoutFn = setTimeout,
      clearTimeoutFn = clearTimeout,
      setIntervalFn = setInterval,
      clearIntervalFn = clearInterval,
      baseReconnectMs = 3000,
      maxReconnectMs = 30000,
      maxReconnectAttempts = 10,
      pollingIntervalMs = 5000
    } = options;

    const state = {
      ws: null,
      reconnectTimer: null,
      pollingInterval: null,
      reconnectAttempts: 0,
      isConnecting: false,
      isDisconnecting: false,
      authRejected: false
    };

    const createWs = webSocketFactory || ((url) => new WebSocket(url));

    function stopPolling() {
      if (state.pollingInterval) {
        clearIntervalFn(state.pollingInterval);
        state.pollingInterval = null;
      }
    }

    function setupPolling() {
      if (state.pollingInterval) {
        return;
      }
      state.pollingInterval = setIntervalFn(() => {
        const user = typeof getCurrentUser === 'function' ? getCurrentUser() : null;
        if (user && user.role === 'ADMIN' && typeof onPollTick === 'function') {
          onPollTick();
        }
      }, pollingIntervalMs);
    }

    function clearReconnectTimer() {
      if (state.reconnectTimer) {
        clearTimeoutFn(state.reconnectTimer);
        state.reconnectTimer = null;
      }
    }

    function scheduleReconnect() {
      clearReconnectTimer();

      const token = typeof getToken === 'function' ? getToken() : null;
      const user = typeof getCurrentUser === 'function' ? getCurrentUser() : null;
      if (!token || !user || user.role !== 'ADMIN' || state.isDisconnecting || state.authRejected) {
        return;
      }
      if (state.reconnectAttempts >= maxReconnectAttempts) {
        setupPolling();
        return;
      }

      const delay = Math.min(baseReconnectMs * Math.pow(2, state.reconnectAttempts), maxReconnectMs);
      state.reconnectAttempts += 1;

      state.reconnectTimer = setTimeoutFn(() => {
        state.reconnectTimer = null;
        connect();
      }, delay);
    }

    async function connect() {
      const token = typeof getToken === 'function' ? getToken() : null;
      const user = typeof getCurrentUser === 'function' ? getCurrentUser() : null;
      if (!token || !user || user.role !== 'ADMIN' || state.authRejected) {
        return;
      }

      if (state.isConnecting) {
        return;
      }

      if (state.ws && (state.ws.readyState === 0 || state.ws.readyState === 1)) {
        return;
      }

      state.isConnecting = true;
      state.isDisconnecting = false;

      try {
        const ticketRes = await apiCall('/admin/ws-ticket', { method: 'POST' });
        if (!ticketRes || !ticketRes.ok) {
          if (ticketRes && (ticketRes.status === 401 || ticketRes.status === 403)) {
            state.authRejected = true;
          }
          setupPolling();
          if (!state.authRejected) {
            scheduleReconnect();
          }
          return;
        }

        const ticketData = await ticketRes.json();
        const ticket = ticketData && ticketData.ticket ? String(ticketData.ticket) : '';
        if (!ticket) {
          setupPolling();
          scheduleReconnect();
          return;
        }

        const wsBase = resolveWsBaseFn();
        const wsUrl = `${wsBase}/ws/activity?ticket=${encodeURIComponent(ticket)}`;
        const ws = createWs(wsUrl);
        state.ws = ws;
        let opened = false;

        ws.onopen = () => {
          opened = true;
          state.reconnectAttempts = 0;
          stopPolling();
        };

        ws.onmessage = (event) => {
          try {
            const payload = JSON.parse(event.data);
            if (typeof onActivity === 'function') {
              onActivity(payload);
            }
          } catch (_) {
            // Ignore malformed JSON frames without crashing dashboard
          }
        };

        ws.onclose = (event) => {
          const closedBecauseOfDisconnect = state.isDisconnecting;
          state.ws = null;
          if (!closedBecauseOfDisconnect) {
            if (event && event.code === 1008) {
              state.authRejected = true;
            }
            setupPolling();
            if (!state.authRejected) {
              scheduleReconnect();
            } else if (!opened) {
              stopPolling();
            }
          }
        };

        ws.onerror = () => {
          // Allow onclose to transition into polling / backoff reconnect
        };
      } catch (_) {
        setupPolling();
        scheduleReconnect();
      } finally {
        state.isConnecting = false;
      }
    }

    function disconnect() {
      state.isDisconnecting = true;
      clearReconnectTimer();

      if (state.ws) {
        try {
          state.ws.onopen = null;
          state.ws.onmessage = null;
          state.ws.onclose = null;
          state.ws.onerror = null;
          state.ws.close();
        } catch (_) {
          // Ignore errors closing socket
        }
        state.ws = null;
      }
    }

    function cleanup() {
      disconnect();
      stopPolling();
      state.reconnectAttempts = 0;
      state.authRejected = false;
      state.isDisconnecting = false;
    }

    return {
      state,
      connect,
      disconnect,
      cleanup,
      setupPolling,
      stopPolling,
      scheduleReconnect
    };
  }

  const api = {
    createActivityWsManager
  };

  if (typeof module !== 'undefined' && module.exports) {
    module.exports = api;
  }
  root.JobSphereActivityWs = api;
})(typeof window !== 'undefined' ? window : globalThis);
