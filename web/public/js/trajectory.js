// Centripetal Catmull-Rom smooth trajectory canvas renderer matching Mobile & Desktop clients.

function distSq(a, b) {
  const dx = a.x - b.x;
  const dy = a.y - b.y;
  return dx * dx + dy * dy;
}

function catmullPoint(p0, p1, p2, p3, t, alpha = 0.5) {
  const t01 = Math.pow(Math.max(distSq(p0, p1), 1e-4), alpha * 0.5);
  const t12 = Math.pow(Math.max(distSq(p1, p2), 1e-4), alpha * 0.5);
  const t23 = Math.pow(Math.max(distSq(p2, p3), 1e-4), alpha * 0.5);

  const m1x = (p2.x - p1.x + t12 * ((p1.x - p0.x) / t01 - (p2.x - p0.x) / (t01 + t12)));
  const m1y = (p2.y - p1.y + t12 * ((p1.y - p0.y) / t01 - (p2.y - p0.y) / (t01 + t12)));
  const m2x = (p2.x - p1.x + t12 * ((p3.x - p2.x) / t23 - (p3.x - p1.x) / (t12 + t23)));
  const m2y = (p2.y - p1.y + t12 * ((p3.y - p2.y) / t23 - (p3.y - p1.y) / (t12 + t23)));

  const c1x = p1.x + m1x / 3;
  const c1y = p1.y + m1y / 3;
  const c2x = p2.x - m2x / 3;
  const c2y = p2.y - m2y / 3;

  return { c1x, c1y, c2x, c2y, endX: p2.x, endY: p2.y };
}

function prepareTrajectory(points) {
  if (!Array.isArray(points) || points.length < 2) return null;
  // An isolated bad first fix must not zoom the entire corrected route out.
  if (points[1].breakBefore) points = points.slice(1);
  if (points.length < 2) return null;
  const origin = points[0];
  if (!Number.isFinite(origin.lat) || !Number.isFinite(origin.lon)) return null;
  const cosLat0 = Math.max(1e-6, Math.cos((origin.lat * Math.PI) / 180));

  const filtered = [];
  for (let i = 0; i < points.length; i++) {
    const pt = points[i];
    if (!Number.isFinite(pt.lat) || !Number.isFinite(pt.lon)) continue;
    const mx = (pt.lon - origin.lon) * cosLat0 * 111320;
    const my = (pt.lat - origin.lat) * 111320;
    const isLast = i === points.length - 1;
    if (filtered.length === 0 || pt.breakBefore) {
      filtered.push({ x: mx, y: my, breakBefore: pt.breakBefore });
    } else {
      const prev = filtered[filtered.length - 1];
      const d2 = (mx - prev.x) ** 2 + (my - prev.y) ** 2;
      if (d2 >= 0.0025 || (isLast && filtered.length === 1)) {
        filtered.push({ x: mx, y: my });
      } else if (isLast) {
        filtered[filtered.length - 1] = { x: mx, y: my, breakBefore: prev.breakBefore };
      }
    }
  }

  if (filtered.length < 2) return null;

  let minX = Infinity, maxX = -Infinity, minY = Infinity, maxY = -Infinity;
  for (const p of filtered) {
    if (p.x < minX) minX = p.x;
    if (p.x > maxX) maxX = p.x;
    if (p.y < minY) minY = p.y;
    if (p.y > maxY) maxY = p.y;
  }

  const dxSpan = maxX - minX;
  const dySpan = maxY - minY;
  const midX = (minX + maxX) * 0.5;
  const midY = (minY + maxY) * 0.5;
  const spanMeters = Math.round(Math.max(dxSpan, dySpan));

  const segments = [];
  if (filtered.length === 2 && !filtered[1].breakBefore) {
    const a = filtered[0];
    const b = filtered[1];
    segments.push({
      c1x: a.x + (b.x - a.x) / 3,
      c1y: a.y + (b.y - a.y) / 3,
      c2x: a.x + ((b.x - a.x) * 2) / 3,
      c2y: a.y + ((b.y - a.y) * 2) / 3,
      endX: b.x,
      endY: b.y
    });
  } else {
    for (let i = 0; i < filtered.length - 1; i++) {
      const p1 = filtered[i];
      const p2 = filtered[i + 1];
      if (p2.breakBefore) {
        segments.push({ move: p2 });
        continue;
      }
      const p0 = i > 0 && !p1.breakBefore ? filtered[i - 1] : p1;
      const p3 = i + 2 < filtered.length && !filtered[i + 2].breakBefore ? filtered[i + 2] : p2;
      segments.push(catmullPoint(p0, p1, p2, p3));
    }
  }

  return { start: filtered[0], end: filtered[filtered.length - 1], segments, midX, midY, dxSpan, dySpan, spanMeters };
}

export function drawTrajectory(canvas, points, accentColor = '#22C55E', scaleLabelEl = null) {
  const rect = canvas.getBoundingClientRect();
  const w = Math.max(200, Math.round(rect.width || 300));
  const h = Math.max(120, Math.round(rect.height || 150));
  const dpr = Math.min(window.devicePixelRatio || 1, 2);

  if (canvas.width !== w * dpr || canvas.height !== h * dpr) {
    canvas.width = w * dpr;
    canvas.height = h * dpr;
  }

  const ctx = canvas.getContext('2d');
  ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
  ctx.clearRect(0, 0, w, h);

  // Subtle telemetry grid
  ctx.strokeStyle = 'rgba(36, 49, 74, 0.55)';
  ctx.lineWidth = 1;
  for (let i = 1; i < 4; i++) {
    const x = Math.round((w * i) / 4) + 0.5;
    ctx.beginPath(); ctx.moveTo(x, 0); ctx.lineTo(x, h); ctx.stroke();
  }
  for (let j = 1; j < 3; j++) {
    const y = Math.round((h * j) / 3) + 0.5;
    ctx.beginPath(); ctx.moveTo(0, y); ctx.lineTo(w, y); ctx.stroke();
  }

  const prepared = prepareTrajectory(points);
  if (!prepared) {
    ctx.fillStyle = accentColor;
    ctx.globalAlpha = 0.16;
    ctx.beginPath();
    ctx.arc(w * 0.5, h * 0.5, 18, 0, Math.PI * 2);
    ctx.fill();
    ctx.globalAlpha = 0.45;
    ctx.strokeStyle = accentColor;
    ctx.lineWidth = 1.5;
    ctx.beginPath();
    ctx.arc(w * 0.5, h * 0.5, 6, 0, Math.PI * 2);
    ctx.stroke();
    ctx.globalAlpha = 1;
    if (scaleLabelEl) scaleLabelEl.textContent = points?.length ? 'Позиция получена' : 'Ожидание GPS';
    return;
  }

  if (scaleLabelEl) {
    scaleLabelEl.textContent = prepared.spanMeters > 0 ? `масштаб ~${prepared.spanMeters} м` : 'На месте';
  }

  const pad = 16;
  const availW = Math.max(1, w - pad * 2);
  const availH = Math.max(1, h - pad * 2);
  const halfW = w * 0.5;
  const halfH = h * 0.5;

  let sx = halfW, sy = halfH, ex = halfW, ey = halfH;
  const breaks = [];
  const drawPath = () => {
    breaks.length = 0;
    ctx.beginPath();
    if (prepared.dxSpan < 0.5 && prepared.dySpan < 0.5) {
      ctx.moveTo(halfW, halfH);
      ctx.lineTo(halfW + 0.5, halfH);
    } else {
      const scale = Math.min(availW / Math.max(1, prepared.dxSpan), availH / Math.max(1, prepared.dySpan));
      const mapX = (mx) => halfW + (mx - prepared.midX) * scale;
      const mapY = (my) => halfH - (my - prepared.midY) * scale;
      sx = mapX(prepared.start.x);
      sy = mapY(prepared.start.y);
      ex = mapX(prepared.end.x);
      ey = mapY(prepared.end.y);
      ctx.moveTo(sx, sy);
      for (const seg of prepared.segments) {
        if (seg.move) {
          const x = mapX(seg.move.x), y = mapY(seg.move.y);
          ctx.moveTo(x, y);
          breaks.push({ x, y });
          continue;
        }
        ctx.bezierCurveTo(mapX(seg.c1x), mapY(seg.c1y), mapX(seg.c2x), mapY(seg.c2y), mapX(seg.endX), mapY(seg.endY));
      }
    }
  };

  ctx.lineCap = 'round';
  ctx.lineJoin = 'round';
  ctx.strokeStyle = accentColor;

  ctx.globalAlpha = 0.14;
  ctx.lineWidth = 9;
  drawPath();
  ctx.stroke();

  ctx.globalAlpha = 0.30;
  ctx.lineWidth = 5;
  drawPath();
  ctx.stroke();

  ctx.globalAlpha = 1;
  ctx.lineWidth = 2.6;
  drawPath();
  ctx.stroke();

  // Hollow amber markers indicate a new section, never a traversed gap.
  if (prepared.start.breakBefore) breaks.push({ x: sx, y: sy });
  for (const { x, y } of breaks) {
    ctx.strokeStyle = '#F59E0B';
    ctx.lineWidth = 2;
    ctx.beginPath(); ctx.arc(x, y, 7, 0, Math.PI * 2); ctx.stroke();
  }

  // Start point
  ctx.fillStyle = '#121928';
  ctx.beginPath(); ctx.arc(sx, sy, 5, 0, Math.PI * 2); ctx.fill();
  ctx.strokeStyle = '#94A3B8';
  ctx.lineWidth = 1.5;
  ctx.stroke();
  ctx.fillStyle = accentColor;
  ctx.beginPath(); ctx.arc(sx, sy, 2, 0, Math.PI * 2); ctx.fill();

  // Current end point with halo
  ctx.fillStyle = accentColor;
  ctx.globalAlpha = 0.2;
  ctx.beginPath(); ctx.arc(ex, ey, 12, 0, Math.PI * 2); ctx.fill();
  ctx.globalAlpha = 0.4;
  ctx.beginPath(); ctx.arc(ex, ey, 7.5, 0, Math.PI * 2); ctx.fill();
  ctx.globalAlpha = 1;
  ctx.beginPath(); ctx.arc(ex, ey, 4.5, 0, Math.PI * 2); ctx.fill();
  ctx.fillStyle = '#FFFFFF';
  ctx.beginPath(); ctx.arc(ex, ey, 2, 0, Math.PI * 2); ctx.fill();
}
