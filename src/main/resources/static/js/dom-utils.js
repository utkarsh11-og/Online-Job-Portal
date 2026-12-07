(function (root) {
  'use strict';

  const HTML_ESCAPE_MAP = {
    '&': '&amp;',
    '<': '&lt;',
    '>': '&gt;',
    '"': '&quot;',
    "'": '&#39;',
    '`': '&#96;'
  };

  function escapeHtml(value) {
    if (value === null || value === undefined) {
      return '';
    }
    return String(value).replace(/[&<>"'`]/g, (ch) => HTML_ESCAPE_MAP[ch]);
  }

  function safeClassToken(value, fallback = 'default') {
    const raw = value === null || value === undefined ? '' : String(value).trim();
    const cleaned = raw.replace(/[^a-zA-Z0-9_-]/g, '');
    return cleaned || fallback;
  }

  function createToastElement(doc, message, type = 'info') {
    const safeType = ['success', 'error', 'info', 'warning'].includes(type) ? type : 'info';
    const toast = doc.createElement('div');
    toast.className = `toast ${safeType}`;

    const svgNS = 'http://www.w3.org/2000/svg';
    const svg = doc.createElementNS(svgNS, 'svg');
    svg.setAttribute('width', '18');
    svg.setAttribute('height', '18');
    svg.setAttribute('viewBox', '0 0 24 24');
    svg.setAttribute('fill', 'none');
    svg.setAttribute('stroke', 'currentColor');
    svg.setAttribute('stroke-width', '2');

    if (safeType === 'success') {
      const path = doc.createElementNS(svgNS, 'path');
      path.setAttribute('d', 'M22 11.08V12a10 10 0 1 1-5.93-9.14');
      const polyline = doc.createElementNS(svgNS, 'polyline');
      polyline.setAttribute('points', '22 4 12 14.01 9 11.01');
      svg.appendChild(path);
      svg.appendChild(polyline);
    } else {
      const circle = doc.createElementNS(svgNS, 'circle');
      circle.setAttribute('cx', '12');
      circle.setAttribute('cy', '12');
      circle.setAttribute('r', '10');
      const line1 = doc.createElementNS(svgNS, 'line');
      line1.setAttribute('x1', '12');
      line1.setAttribute('y1', '8');
      line1.setAttribute('x2', '12');
      line1.setAttribute('y2', '12');
      const line2 = doc.createElementNS(svgNS, 'line');
      line2.setAttribute('x1', '12');
      line2.setAttribute('y1', '16');
      line2.setAttribute('x2', '12.01');
      line2.setAttribute('y2', '16');
      svg.appendChild(circle);
      svg.appendChild(line1);
      svg.appendChild(line2);
    }

    const span = doc.createElement('span');
    span.textContent = message === null || message === undefined ? '' : String(message);

    toast.appendChild(svg);
    toast.appendChild(span);
    return toast;
  }

  function createActivityItemElement(doc, activity, formatDateFn) {
    const item = doc.createElement('div');
    item.className = 'activity-item';
    if (activity && activity.id !== undefined && activity.id !== null) {
      item.dataset.activityId = String(activity.id);
    }

    const svgNS = 'http://www.w3.org/2000/svg';
    const iconBox = doc.createElement('div');
    iconBox.className = 'activity-icon-box';
    const svg = doc.createElementNS(svgNS, 'svg');
    svg.setAttribute('width', '18');
    svg.setAttribute('height', '18');
    svg.setAttribute('viewBox', '0 0 24 24');
    svg.setAttribute('fill', 'none');
    svg.setAttribute('stroke', 'currentColor');
    svg.setAttribute('stroke-width', '2');
    const polyline = doc.createElementNS(svgNS, 'polyline');
    polyline.setAttribute('points', '22 12 18 12 15 21 9 3 6 12 2 12');
    svg.appendChild(polyline);
    iconBox.appendChild(svg);

    const content = doc.createElement('div');
    content.className = 'activity-content';

    const title = doc.createElement('div');
    title.className = 'activity-title';
    const detailsText = activity && (activity.details !== undefined ? activity.details : activity.message);
    title.textContent = detailsText ? String(detailsText) : '';

    const meta = doc.createElement('div');
    meta.className = 'activity-meta';

    const actorSpan = doc.createElement('span');
    const strong = doc.createElement('strong');
    strong.textContent = activity && activity.userEmail ? String(activity.userEmail) : 'System';
    actorSpan.appendChild(strong);
    meta.appendChild(actorSpan);

    if (activity && activity.userRole) {
      meta.appendChild(doc.createTextNode(' • '));
      const roleSpan = doc.createElement('span');
      roleSpan.className = `role-tag ${safeClassToken(String(activity.userRole).toLowerCase(), 'user')}`;
      roleSpan.textContent = String(activity.userRole);
      meta.appendChild(roleSpan);
    }

    meta.appendChild(doc.createTextNode(' • '));
    const timeSpan = doc.createElement('span');
    const rawTime = activity ? (activity.timestamp !== undefined ? activity.timestamp : activity.createdAt) : null;
    timeSpan.textContent = typeof formatDateFn === 'function' ? formatDateFn(rawTime) : String(rawTime || '');
    meta.appendChild(timeSpan);

    content.appendChild(title);
    content.appendChild(meta);
    item.appendChild(iconBox);
    item.appendChild(content);
    return item;
  }

  const api = {
    escapeHtml,
    safeClassToken,
    createToastElement,
    createActivityItemElement
  };

  if (typeof module !== 'undefined' && module.exports) {
    module.exports = api;
  }
  root.JobSphereDom = api;
})(typeof window !== 'undefined' ? window : globalThis);
