'use strict';
/* 약 지도 웹앱 - 장소(places)와 약(medicines) 분리 모델. 순수 로직은 Node 테스트에서도 쓴다. */
const MM_KEY = 'medicine-map-data-v1';
const MM_ROOMS = ['거실', '부엌', '안방', '1번 방', '2번 방', '3번 방', '화장실', '현관'];

function mmEmptyData() { return { places: [], medicines: [], customMap: null, lastBackup: 0, nextId: 1, starId: null }; }
function mmNormalize(data) {
  const d = Object.assign(mmEmptyData(), data || {});
  if (!Array.isArray(d.places)) d.places = [];
  if (!Array.isArray(d.medicines)) d.medicines = [];
  for (const p of d.places) if (p.front === undefined) p.front = null;
  if (d.starId != null && !d.medicines.some(m => m.id === d.starId)) d.starId = null;
  return d;
}
function mmPlaceById(data, id) { return data.places.find(p => p.id === id) || null; }
function mmMedicinesInPlace(data, placeId) { return data.medicines.filter(m => m.placeId === placeId); }
function mmAddPlace(data, fields) {
  const p = Object.assign({ id: data.nextId++, room: '거실', spot: '', photo: null, front: null, x: 0.5, y: 0.5, arrowX: 0.5, arrowY: 0.2 }, fields);
  data.places.push(p); return p;
}
function mmAddMedicine(data, fields) {
  const m = Object.assign({ id: data.nextId++, placeId: 0, name: '', expiry: '', note: '' }, fields);
  data.medicines.push(m); return m;
}
/* 약을 지우거나 옮긴 뒤, 약이 0개가 된 장소는 함께 지운다. 지웠으면 true. */
function mmCleanupPlace(data, placeId) {
  if (mmMedicinesInPlace(data, placeId).length > 0) return false;
  data.places = data.places.filter(p => p.id !== placeId);
  return true;
}
/* 백업 format 1 (안드로이드 구 형식: 약마다 장소 중복) 을 장소/약으로 묶는다. */
function mmImportFormat1(items) {
  const data = mmEmptyData();
  const byKey = new Map();
  for (const j of items) {
    const key = j.room + '\u0000' + j.spot;
    let place = byKey.get(key);
    if (!place) {
      let photo = null;
      if (j.photoData) photo = 'data:image/jpeg;base64,' + j.photoData;
      place = mmAddPlace(data, { room: j.room, spot: j.spot, photo, x: j.x, y: j.y, arrowX: j.arrowX ?? 0.5, arrowY: j.arrowY ?? 0.2 });
      byKey.set(key, place);
    }
    mmAddMedicine(data, { placeId: place.id, name: j.name, expiry: j.expiry || '', note: j.note || '' });
  }
  return data;
}
/* 백업 format 2 (장소/약 분리). photoData(Base64)가 있으면 dataURL로 바꾼다. */
function mmImportFormat2(backup) {
  const data = mmEmptyData();
  const idMap = new Map();
  for (const j of backup.places || []) {
    let photo = null;
    if (j.photoData) photo = 'data:image/jpeg;base64,' + j.photoData;
    else if (typeof j.photo === 'string' && j.photo.startsWith('data:')) photo = j.photo;
    const p = mmAddPlace(data, { room: j.room, spot: j.spot, photo, front: j.front || null, x: j.x, y: j.y, arrowX: j.arrowX ?? 0.5, arrowY: j.arrowY ?? 0.2 });
    idMap.set(j.id, p.id);
  }
  const medIdMap = new Map();
  for (const j of backup.medicines || []) {
    const placeId = idMap.get(j.placeId);
    if (placeId == null) continue;
    const nm = mmAddMedicine(data, { placeId, name: j.name, expiry: j.expiry || '', note: j.note || '' });
    medIdMap.set(j.id, nm.id);
  }
  if (typeof backup.customMap === 'string' && backup.customMap.startsWith('data:')) data.customMap = backup.customMap;
  if (backup.starId != null && medIdMap.has(backup.starId)) data.starId = medIdMap.get(backup.starId);
  return data;
}
function mmImportBackup(backup) {
  if (!backup || typeof backup !== 'object') throw new Error('잘못된 백업 파일');
  if (backup.format === 2) return mmImportFormat2(backup);
  if (backup.format === 1) return mmImportFormat1(backup.medicines || []);
  throw new Error('지원하지 않는 백업 형식');
}
function mmExportBackup(data) {
  return { format: 2, app: 'medicine-map-web', places: data.places, medicines: data.medicines, customMap: data.customMap, starId: data.starId ?? null };
}

/* 가구 정면 일러스트 (뮤즈 제작). 지도와 같은 따뜻한 평면 스타일. */
const MM_FRONTS = [
  ['drawers', '서랍장'], ['dresser', '화장대'], ['tvstand', 'TV장'], ['bookshelf', '책장'],
  ['wardrobe', '옷장'], ['shoecab', '신발장'], ['fridge', '냉장고'], ['kitchencab', '부엌 수납장'],
  ['piano', '피아노'], ['cabinet', '수납장']
];
function mmFrontOf(place) {
  if (place.front && MM_FRONTS.some(f => f[0] === place.front)) return place.front;
  const s = place.spot || '';
  if (s.includes('TV')) return 'tvstand';
  if (s.includes('화장대')) return 'dresser';
  if (s.includes('책장')) return 'bookshelf';
  if (s.includes('옷장')) return 'wardrobe';
  if (s.includes('신발')) return 'shoecab';
  if (s.includes('냉장고')) return 'fridge';
  if (s.includes('피아노')) return 'piano';
  if (s.includes('싱크') || s.includes('부엌')) return 'kitchencab';
  if (s.includes('서랍')) return 'drawers';
  return 'cabinet';
}
function mmFrontSVG(key) {
  const W = '#d9a05f', D = '#b17f53', L = '#8a6742', BG = '#f7ecda', IN = '#efcf9f';
  const head = '<svg viewBox="0 0 320 240" xmlns="http://www.w3.org/2000/svg" role="img" aria-label="가구 정면 그림"><rect width="320" height="240" fill="' + BG + '"/>';
  const tail = '</svg>';
  const drawer = (x, y, w, h) => '<rect x="' + x + '" y="' + y + '" width="' + w + '" height="' + h + '" rx="5" fill="' + IN + '" stroke="' + L + '" stroke-width="3"/><rect x="' + (x + w / 2 - 16) + '" y="' + (y + h / 2 - 4) + '" width="32" height="8" rx="4" fill="' + D + '"/>';
  const body = (x, y, w, h) => '<rect x="' + x + '" y="' + y + '" width="' + w + '" height="' + h + '" rx="8" fill="' + W + '" stroke="' + L + '" stroke-width="4"/>';
  switch (key) {
    case 'drawers': return head + body(70, 45, 180, 155) + drawer(82, 57, 156, 40) + drawer(82, 105, 156, 40) + drawer(82, 153, 156, 38) + tail;
    case 'dresser': return head + '<rect x="118" y="18" width="84" height="72" rx="34" fill="#cfe4ea" stroke="' + L + '" stroke-width="4"/>' + body(55, 105, 210, 95) + drawer(67, 118, 84, 34) + drawer(169, 118, 84, 34) + drawer(67, 160, 84, 30) + drawer(169, 160, 84, 30) + '<rect x="76" y="82" width="10" height="22" rx="3" fill="#e7b7c8"/><rect x="234" y="82" width="10" height="22" rx="3" fill="#a9c6a4"/>' + tail;
    case 'tvstand': return head + '<rect x="80" y="22" width="160" height="92" rx="6" fill="#3c4a52" stroke="#22303a" stroke-width="5"/><rect x="92" y="34" width="136" height="68" rx="3" fill="#7d99a8"/>' + body(45, 128, 230, 76) + drawer(57, 140, 96, 24) + '<rect x="167" y="140" width="96" height="52" rx="5" fill="' + IN + '" stroke="' + L + '" stroke-width="3"/><rect x="57" y="172" width="96" height="24" rx="5" fill="' + IN + '" stroke="' + L + '" stroke-width="3"/>' + tail;
    case 'bookshelf': {
      let books = '';
      const cols = ['#c96f5a', '#7fae7a', '#5a84a8', '#e0b34e', '#a678b0', '#c96f5a', '#7fae7a'];
      for (let sh = 0; sh < 3; sh++) {
        const y = 34 + sh * 58;
        for (let i = 0; i < 7; i++) books += '<rect x="' + (92 + i * 19) + '" y="' + (y + 8) + '" width="13" height="34" rx="2" fill="' + cols[(i + sh * 2) % 7] + '"/>';
        books += '<rect x="82" y="' + (y + 44) + '" width="156" height="8" fill="' + D + '"/>';
      }
      return head + '<rect x="74" y="22" width="172" height="196" rx="6" fill="' + W + '" stroke="' + L + '" stroke-width="4"/>' + books + tail;
    }
    case 'wardrobe': return head + body(72, 22, 176, 196) + '<rect x="84" y="34" width="88" height="172" rx="5" fill="' + IN + '" stroke="' + L + '" stroke-width="3"/><circle cx="160" cy="120" r="5" fill="' + D + '"/>' + drawer(182, 34, 54, 38) + drawer(182, 80, 54, 38) + drawer(182, 126, 54, 38) + drawer(182, 172, 54, 34) + tail;
    case 'shoecab': {
      let rows = '';
      for (let r = 0; r < 4; r++) {
        const y = 36 + r * 46;
        rows += '<rect x="106" y="' + y + '" width="108" height="36" rx="5" fill="' + IN + '" stroke="' + L + '" stroke-width="3"/>';
        rows += '<path d="M122 ' + (y + 24) + ' q10 -12 24 -6 l14 6 z" fill="#a678b0"/><path d="M168 ' + (y + 24) + ' q10 -12 24 -6 l14 6 z" fill="#c96f5a"/>';
      }
      return head + body(96, 24, 128, 192) + rows + tail;
    }
    case 'fridge': return head + '<rect x="102" y="18" width="116" height="198" rx="12" fill="#dfe5e2" stroke="#93a29b" stroke-width="4"/><rect x="102" y="86" width="116" height="6" fill="#93a29b"/><rect x="196" y="40" width="7" height="34" rx="3" fill="#93a29b"/><rect x="196" y="104" width="7" height="52" rx="3" fill="#93a29b"/><rect x="118" y="34" width="30" height="20" rx="3" fill="#bcd2ea"/>' + tail;
    case 'kitchencab': return head + '<rect x="52" y="30" width="216" height="52" rx="6" fill="' + W + '" stroke="' + L + '" stroke-width="4"/><rect x="66" y="42" width="88" height="28" rx="4" fill="' + IN + '" stroke="' + L + '" stroke-width="3"/><rect x="166" y="42" width="88" height="28" rx="4" fill="' + IN + '" stroke="' + L + '" stroke-width="3"/><rect x="40" y="98" width="240" height="14" rx="4" fill="#cbb59a" stroke="' + L + '" stroke-width="3"/><rect x="66" y="86" width="74" height="12" rx="5" fill="#aebfc6"/>' + body(52, 112, 216, 96) + drawer(64, 122, 192, 24) + '<rect x="64" y="154" width="90" height="44" rx="5" fill="' + IN + '" stroke="' + L + '" stroke-width="3"/><rect x="166" y="154" width="90" height="44" rx="5" fill="' + IN + '" stroke="' + L + '" stroke-width="3"/>' + tail;
    case 'piano': {
      let keys = '';
      for (let i = 0; i < 14; i++) keys += '<rect x="' + (96 + i * 9.4) + '" y="128" width="8" height="26" fill="#fff" stroke="#999" stroke-width="0.7"/>';
      for (let i = 0; i < 10; i++) keys += '<rect x="' + (103 + i * 13.2) + '" y="128" width="5" height="16" fill="#2c2c2c"/>';
      return head + body(66, 26, 188, 172) + '<rect x="78" y="38" width="164" height="66" rx="5" fill="#a5713d" stroke="' + L + '" stroke-width="3"/><rect x="86" y="112" width="148" height="10" fill="#e7b7c8"/>' + keys + '<rect x="86" y="168" width="148" height="18" rx="4" fill="#a5713d"/>' + tail;
    }
    default: return head + body(60, 50, 200, 150) + drawer(72, 62, 176, 30) + '<rect x="72" y="102" width="82" height="86" rx="5" fill="' + IN + '" stroke="' + L + '" stroke-width="3"/><rect x="166" y="102" width="82" height="86" rx="5" fill="' + IN + '" stroke="' + L + '" stroke-width="3"/><circle cx="148" cy="145" r="5" fill="' + D + '"/><circle cx="172" cy="145" r="5" fill="' + D + '"/>' + tail;
  }
}

/* 저장 복원 규칙: localStorage가 비었는데 볼트에 실제 기록이 있으면 볼트 쪽을 쓴다. */
function mmRestore(localRaw, vaultRaw) {
  if (localRaw) {
    try { const d = mmNormalize(JSON.parse(localRaw)); if (d.places.length || d.medicines.length) return localRaw; } catch { }
  }
  if (vaultRaw) {
    try { const v = mmNormalize(JSON.parse(vaultRaw)); if (v.places.length || v.medicines.length) return vaultRaw; } catch { }
  }
  return localRaw || vaultRaw || null;
}

if (typeof module !== 'undefined' && module.exports) {
  module.exports = { MM_FRONTS, mmFrontOf, mmFrontSVG, MM_KEY, MM_ROOMS, mmEmptyData, mmNormalize, mmPlaceById, mmMedicinesInPlace, mmAddPlace, mmAddMedicine, mmCleanupPlace, mmImportFormat1, mmImportFormat2, mmImportBackup, mmExportBackup, mmRestore };
}

/* ---------------- 브라우저 전용 ---------------- */
if (typeof document !== 'undefined') {
  let data = mmEmptyData();
  let vaultReady = false;
  let placing = false;
  let movingPlace = null;
  let zoom = 1, panX = 0, panY = 0;
  const $ = s => document.querySelector(s);

  /* IndexedDB 볼트: localStorage와 같은 payload를 미러링한다. */
  function vaultOpen() {
    return new Promise((resolve, reject) => {
      const req = indexedDB.open('medicine-map-vault', 1);
      req.onupgradeneeded = () => req.result.createObjectStore('kv');
      req.onsuccess = () => resolve(req.result);
      req.onerror = () => reject(req.error);
    });
  }
  async function vaultGet(key) {
    try {
      const db = await vaultOpen();
      return await new Promise((resolve, reject) => {
        const r = db.transaction('kv').objectStore('kv').get(key);
        r.onsuccess = () => resolve(r.result || null); r.onerror = () => reject(r.error);
      });
    } catch { return null; }
  }
  async function vaultSet(key, value) {
    try {
      const db = await vaultOpen();
      await new Promise((resolve, reject) => {
        const r = db.transaction('kv', 'readwrite').objectStore('kv').put(value, key);
        r.onsuccess = () => resolve(); r.onerror = () => reject(r.error);
      });
    } catch { /* 볼트 실패는 본 저장을 막지 않는다 */ }
  }
  async function vaultDelete(key) {
    try {
      const db = await vaultOpen();
      await new Promise((resolve, reject) => {
        const r = db.transaction('kv', 'readwrite').objectStore('kv').delete(key);
        r.onsuccess = () => resolve(); r.onerror = () => reject(r.error);
      });
    } catch { }
  }

  function save() {
    const payload = JSON.stringify(data);
    try { localStorage.setItem(MM_KEY, payload); } catch (e) { toast('저장 공간이 부족해요. 사진 용량을 줄이거나 백업 후 정리해주세요.'); }
    if (vaultReady) vaultSet(MM_KEY, payload);
  }
  async function load() {
    let raw = null;
    try { raw = localStorage.getItem(MM_KEY); } catch { }
    const vaultRaw = await vaultGet(MM_KEY);
    // localStorage가 비었는데 볼트에 기록이 있으면 볼트에서 복원한다 (빈 상태가 볼트를 덮지 않게 복원이 먼저).
    const restored = mmRestore(raw, vaultRaw);
    if (restored && restored !== raw) { raw = restored; try { localStorage.setItem(MM_KEY, raw); } catch { } }
    else raw = restored;
    if (raw) { try { data = mmNormalize(JSON.parse(raw)); } catch { data = mmEmptyData(); } }
    vaultReady = true;
    if (navigator.storage && navigator.storage.persist) { try { await navigator.storage.persist(); } catch { } }
    save();
  }

  function toast(msg) {
    const t = $('#toast'); t.textContent = msg; t.classList.add('show');
    setTimeout(() => t.classList.remove('show'), 2600);
  }

  function mapSrc() { return data.customMap || 'sample-map.png'; }

  function render() {
    const img = $('#map-img');
    if (img.getAttribute('src') !== mapSrc()) img.src = mapSrc();
    const pins = $('#pins'); pins.replaceChildren();
    for (const p of data.places) {
      const count = mmMedicinesInPlace(data, p.id).length;
      if (!count) continue;
      const b = document.createElement('button');
      b.className = 'pin' + (data.starId != null && mmMedicinesInPlace(data, p.id).some(m => m.id === data.starId) ? ' star' : ''); b.style.left = (p.x * 100) + '%'; b.style.top = (p.y * 100) + '%';
      b.setAttribute('aria-label', p.room + ' ' + p.spot + ' 보관 위치 보기');
      b.innerHTML = '+';
      if (count > 1) { const badge = document.createElement('span'); badge.className = 'badge'; badge.textContent = count; b.appendChild(badge); }
      b.onclick = e => { e.stopPropagation(); openPlace(p.id); };
      pins.appendChild(b);
    }
    applyTransform();
    renderStar();
    renderResults();
  }
  function applyTransform() { $('#map-inner').style.transform = `translate(${panX}px,${panY}px) scale(${zoom})`; }

  function renderStar() {
    const box = $('#star-banner'); box.replaceChildren();
    const m = data.medicines.find(x => x.id === data.starId);
    if (!m) {
      const d = document.createElement('p'); d.className = 'star-hint';
      d.textContent = data.medicines.length ? '약 하나를 눌러서 "가장 중요한 약"으로 지정하면, 여기 크게 어디 있는지 보여요.' : '가장 중요한 약 하나를 지정하면, 여기 크게 어디 있는지 보여요.';
      box.appendChild(d); return;
    }
    const p = mmPlaceById(data, m.placeId);
    const label = document.createElement('span'); label.className = 'star-label'; label.textContent = '★ 가장 중요한 약';
    const name = document.createElement('strong'); name.className = 'star-name'; name.textContent = m.name;
    const where = document.createElement('span'); where.className = 'star-where'; where.textContent = p ? p.room + ' · ' + p.spot : '';
    const btn = document.createElement('button'); btn.className = 'star-go'; btn.textContent = '위치 보기';
    btn.onclick = () => { if (p) openPlace(p.id); };
    box.append(label, name, where, btn);
  }

  function renderResults() {
    const box = $('#results'); box.replaceChildren();
    const matches = data.medicines;
    if (!matches.length) {
      const d = document.createElement('p'); d.className = 'empty';
      d.textContent = '아직 등록된 약이 없어요. ＋ 약 추가를 눌러주세요.';
      box.appendChild(d); return;
    }
    for (const m of matches) {
      const p = mmPlaceById(data, m.placeId);
      const b = document.createElement('button'); b.className = 'result';
      const strong = document.createElement('strong'); strong.textContent = (m.id === data.starId ? '★ ' : '') + m.name;
      const span = document.createElement('span'); span.textContent = p ? p.room + ' · ' + p.spot : '';
      b.append(strong, span);
      b.onclick = () => { if (p) openPlace(p.id); };
      box.appendChild(b);
    }
  }

  function closeModal() { $('#modal-backdrop').hidden = true; $('#modal').replaceChildren(); }
  function openModal(title) {
    const back = $('#modal-backdrop'); back.hidden = false;
    const modal = $('#modal'); modal.replaceChildren();
    const h = document.createElement('h2'); h.textContent = title; modal.appendChild(h);
    return modal;
  }
  function modalButton(modal, label, fn, primary) {
    const b = document.createElement('button'); b.className = 'mbtn' + (primary ? ' primary' : ''); b.textContent = label;
    b.onclick = fn; modal.appendChild(b); return b;
  }
  function field(modal, label, value, placeholder) {
    const wrap = document.createElement('label'); wrap.className = 'field';
    const span = document.createElement('span'); span.textContent = label;
    const input = document.createElement('input'); input.value = value || ''; input.placeholder = placeholder || '';
    wrap.append(span, input); modal.appendChild(wrap); return input;
  }
  function roomField(modal, value) {
    const wrap = document.createElement('label'); wrap.className = 'field';
    const span = document.createElement('span'); span.textContent = '방';
    const sel = document.createElement('select');
    for (const r of MM_ROOMS) { const o = document.createElement('option'); o.value = r; o.textContent = r; if (r === value) o.selected = true; sel.appendChild(o); }
    wrap.append(span, sel); modal.appendChild(wrap); return sel;
  }
  function frontField(modal, value) {
    const wrap = document.createElement('label'); wrap.className = 'field';
    const span = document.createElement('span'); span.textContent = '가구 종류 · 정면 그림';
    const sel = document.createElement('select');
    const auto = document.createElement('option'); auto.value = ''; auto.textContent = '자동 · 자리 이름으로 정하기'; sel.appendChild(auto);
    for (const [key, label] of MM_FRONTS) { const o = document.createElement('option'); o.value = key; o.textContent = label; if (key === value) o.selected = true; sel.appendChild(o); }
    wrap.append(span, sel); modal.appendChild(wrap); return sel;
  }
  function photoField(modal, current, onChange) {
    const wrap = document.createElement('div'); wrap.className = 'field';
    const span = document.createElement('span'); span.textContent = '가구 정면 사진';
    const btn = document.createElement('button'); btn.className = 'mbtn'; btn.type = 'button';
    btn.textContent = current ? '사진 변경' : '사진 선택';
    const input = document.createElement('input'); input.type = 'file'; input.accept = 'image/*'; input.hidden = true;
    btn.onclick = () => input.click();
    input.onchange = async () => { if (input.files[0]) { onChange(await resizeImage(input.files[0], 1200)); btn.textContent = '사진 선택됨'; } };
    wrap.append(span, btn, input); modal.appendChild(wrap);
  }
  function resizeImage(file, maxSide) {
    return new Promise((resolve, reject) => {
      const img = new Image();
      img.onload = () => {
        const scale = Math.min(1, maxSide / Math.max(img.width, img.height));
        const c = document.createElement('canvas');
        c.width = Math.round(img.width * scale); c.height = Math.round(img.height * scale);
        c.getContext('2d').drawImage(img, 0, 0, c.width, c.height);
        URL.revokeObjectURL(img.src);
        resolve(c.toDataURL('image/jpeg', 0.82));
      };
      img.onerror = reject;
      img.src = URL.createObjectURL(file);
    });
  }

  function openPlace(placeId) {
    const p = mmPlaceById(data, placeId); if (!p) return;
    const modal = openModal('보관 위치');
    const cab = document.createElement('div'); cab.className = 'cabinet';
    if (p.photo) { const im = document.createElement('img'); im.src = p.photo; im.alt = '보관 가구 정면 사진'; cab.appendChild(im); }
    else { const ill = document.createElement('div'); ill.className = 'front-ill'; ill.innerHTML = mmFrontSVG(mmFrontOf(p)); cab.appendChild(ill); }
    const arrow = document.createElement('span'); arrow.className = 'arrow'; arrow.textContent = '▼';
    arrow.style.left = (p.arrowX * 100) + '%'; arrow.style.top = (p.arrowY * 100) + '%';
    cab.appendChild(arrow);
    cab.onclick = e => {
      const r = cab.getBoundingClientRect();
      p.arrowX = Math.min(0.9, Math.max(0.1, (e.clientX - r.left) / r.width));
      p.arrowY = Math.min(0.85, Math.max(0.05, (e.clientY - r.top) / r.height));
      arrow.style.left = (p.arrowX * 100) + '%'; arrow.style.top = (p.arrowY * 100) + '%';
      save(); toast('화살표 위치 저장 · 이 장소의 모든 약에 적용돼요');
    };
    modal.appendChild(cab);
    const where = document.createElement('p'); where.className = 'where'; where.textContent = p.room + ' · ' + p.spot; modal.appendChild(where);
    { const hint = document.createElement('p'); hint.className = 'hint'; hint.textContent = (p.photo ? '사진' : '그림') + '에서 약이 있는 곳을 누르면 화살표가 이동해요.'; modal.appendChild(hint); }
    for (const m of mmMedicinesInPlace(data, p.id)) {
      modalButton(modal, m.name + ' · 정보 보기', () => openMedicine(m.id));
    }
    modalButton(modal, '＋ 이 장소에 약 추가', () => medicineForm(null, p.id), true);
    modalButton(modal, '장소 정보 수정', () => placeForm(p.id));
    modalButton(modal, '핀 위치 변경 · 지도에서 다시 찍기', () => { closeModal(); movingPlace = p.id; placing = true; $('#place-hint').hidden = false; toast('이 장소의 새 위치를 지도에서 누르세요'); });
    modalButton(modal, '닫기', closeModal);
  }

  function openMedicine(medicineId) {
    const m = data.medicines.find(x => x.id === medicineId); if (!m) return;
    const p = mmPlaceById(data, m.placeId);
    const modal = openModal(m.name);
    const lines = [p ? p.room + ' · ' + p.spot : '', m.expiry ? '사용기한  ' + m.expiry : '', m.note ? '메모  ' + m.note : ''].filter(Boolean);
    for (const line of lines) { const el = document.createElement('p'); el.textContent = line; modal.appendChild(el); }
    modalButton(modal, data.starId === m.id ? '가장 중요한 약 지정 해제' : '★ 가장 중요한 약으로 지정', () => {
      data.starId = data.starId === m.id ? null : m.id; save(); render(); closeModal();
      toast(data.starId === m.id ? '가장 중요한 약으로 지정했어요' : '지정을 해제했어요');
    }, data.starId !== m.id);
    modalButton(modal, '정보 수정', () => medicineForm(m, m.placeId), true);
    modalButton(modal, '다른 장소로 이동', () => moveMedicine(m.id));
    modalButton(modal, '삭제', () => {
      if (!confirm(m.name + ' 기록을 삭제할까요?')) return;
      const oldPlace = m.placeId;
      data.medicines = data.medicines.filter(x => x.id !== m.id);
      if (data.starId === m.id) data.starId = null;
      const removed = mmCleanupPlace(data, oldPlace);
      save(); render(); closeModal();
      toast(removed ? '삭제 완료 · 약이 없어진 장소 핀도 함께 지웠어요' : '삭제 완료');
    });
    modalButton(modal, '닫기', closeModal);
  }

  function moveMedicine(medicineId) {
    const m = data.medicines.find(x => x.id === medicineId); if (!m) return;
    const others = data.places.filter(p => p.id !== m.placeId);
    if (!others.length) { toast('옮길 다른 장소가 없어요. 먼저 새 장소를 만들어주세요.'); return; }
    const modal = openModal('어느 장소로 옮길까요?');
    for (const p of others) {
      modalButton(modal, p.room + ' · ' + p.spot, () => {
        const oldPlace = m.placeId; m.placeId = p.id;
        const removed = mmCleanupPlace(data, oldPlace);
        save(); render(); closeModal();
        toast(removed ? '이동 완료 · 비게 된 옛 장소 핀은 지웠어요' : '이동 완료');
      });
    }
    modalButton(modal, '취소', closeModal);
  }

  function medicineForm(medicine, placeId) {
    const p = mmPlaceById(data, placeId); if (!p) return;
    const modal = openModal(medicine ? '약 정보 수정' : '약 추가');
    const where = document.createElement('p'); where.className = 'where'; where.textContent = p.room + ' · ' + p.spot; modal.appendChild(where);
    const name = field(modal, '약 이름', medicine ? medicine.name : '', '');
    const expiry = field(modal, '사용기한', medicine ? medicine.expiry : '', '예: 2027-12');
    const note = field(modal, '메모 · 선택 사항', medicine ? medicine.note : '', '');
    modalButton(modal, '저장', () => {
      const value = name.value.trim();
      if (!value) { name.focus(); name.placeholder = '약 이름을 입력하세요'; return; }
      if (medicine) { medicine.name = value; medicine.expiry = expiry.value.trim(); medicine.note = note.value.trim(); }
      else mmAddMedicine(data, { placeId, name: value, expiry: expiry.value.trim(), note: note.value.trim() });
      save(); render(); closeModal(); toast('저장 완료');
    }, true);
    modalButton(modal, '취소', closeModal);
  }

  function placeForm(placeId) {
    const p = mmPlaceById(data, placeId); if (!p) return;
    const modal = openModal('장소 정보 수정');
    const room = roomField(modal, p.room);
    const spot = field(modal, '정확한 자리', p.spot, '예: TV장 왼쪽 두 번째 서랍');
    const frontSel = frontField(modal, p.front || '');
    let photo = p.photo;
    photoField(modal, p.photo, v => { photo = v; });
    modalButton(modal, '저장', () => {
      if (!spot.value.trim()) { spot.focus(); return; }
      p.room = room.value; p.spot = spot.value.trim(); p.photo = photo; p.front = frontSel.value || null;
      save(); render(); closeModal(); toast('저장 완료');
    }, true);
    modalButton(modal, '취소', closeModal);
  }

  function newPlaceForm(x, y) {
    const modal = openModal('새 장소에 약 등록');
    const name = field(modal, '약 이름', '', '');
    const room = roomField(modal, '거실');
    const spot = field(modal, '정확한 자리', '', '예: TV장 왼쪽 두 번째 서랍');
    const expiry = field(modal, '사용기한', '', '예: 2027-12');
    const note = field(modal, '메모 · 선택 사항', '', '');
    const frontSel = frontField(modal, '');
    let photo = null;
    photoField(modal, null, v => { photo = v; });
    modalButton(modal, '저장', () => {
      if (!name.value.trim()) { name.focus(); return; }
      if (!spot.value.trim()) { spot.focus(); return; }
      const p = mmAddPlace(data, { room: room.value, spot: spot.value.trim(), photo, front: frontSel.value || null, x, y });
      mmAddMedicine(data, { placeId: p.id, name: name.value.trim(), expiry: expiry.value.trim(), note: note.value.trim() });
      save(); render(); closeModal(); toast('저장 완료');
    }, true);
    modalButton(modal, '취소', closeModal);
  }

  function addChooser() {
    if (!data.places.length) { placing = true; movingPlace = null; $('#place-hint').hidden = false; toast('약을 둔 자리를 지도에서 누르세요'); return; }
    const modal = openModal('어느 장소에 약을 넣을까요?');
    for (const p of data.places) {
      modalButton(modal, `${p.room} · ${p.spot} (약 ${mmMedicinesInPlace(data, p.id).length}개)`, () => medicineForm(null, p.id));
    }
    modalButton(modal, '＋ 새 장소 만들기 · 지도에서 위치 선택', () => { closeModal(); placing = true; movingPlace = null; $('#place-hint').hidden = false; toast('약을 둔 자리를 지도에서 누르세요'); }, true);
    modalButton(modal, '취소', closeModal);
  }

  async function settingsModal() {
    const modal = openModal('설정 · 백업');
    let persisted = false;
    if (navigator.storage && navigator.storage.persisted) { try { persisted = await navigator.storage.persisted(); } catch { } }
    const info = document.createElement('p'); info.className = 'hint';
    info.textContent = '기록 보호: ' + (persisted ? '켜짐 (브라우저가 기록을 지우지 않게 요청됨)' : '기본 (아래 백업을 폰 밖에 보관하세요)')
      + ' · 마지막 백업: ' + (data.lastBackup ? new Date(data.lastBackup).toLocaleDateString('ko-KR') : '아직 없음');
    modal.appendChild(info);
    modalButton(modal, '백업 파일 내보내기', exportBackup, true);
    const importInput = document.createElement('input'); importInput.type = 'file'; importInput.accept = 'application/json'; importInput.hidden = true;
    importInput.onchange = async () => { if (importInput.files[0]) importBackup(importInput.files[0]); };
    modal.appendChild(importInput);
    modalButton(modal, '백업 파일 가져오기', () => importInput.click());
    const mapInput = document.createElement('input'); mapInput.type = 'file'; mapInput.accept = 'image/*'; mapInput.hidden = true;
    mapInput.onchange = async () => {
      if (!mapInput.files[0]) return;
      data.customMap = await resizeImage(mapInput.files[0], 1600);
      save(); render(); closeModal(); toast('지도를 바꿨어요. 핀 위치가 어긋나면 각 장소에서 핀 위치 변경으로 다시 찍어주세요.');
    };
    modal.appendChild(mapInput);
    modalButton(modal, '내 집 지도로 바꾸기 (사진·이미지)', () => mapInput.click());
    if (data.customMap) modalButton(modal, '샘플 지도로 되돌리기', () => { data.customMap = null; save(); render(); closeModal(); toast('샘플 지도로 되돌렸어요'); });
    modalButton(modal, '모든 기록 지우기', async () => {
      if (!confirm('약 기록과 장소, 지도를 모두 지울까요? 백업 파일이 없으면 되돌릴 수 없어요.')) return;
      data = mmEmptyData();
      try { localStorage.removeItem(MM_KEY); } catch { }
      await vaultDelete(MM_KEY);
      save(); render(); closeModal(); toast('모두 지웠어요');
    });
    modalButton(modal, '닫기', closeModal);
  }

  function exportBackup() {
    data.lastBackup = Date.now(); save();
    const blob = new Blob([JSON.stringify(mmExportBackup(data))], { type: 'application/json' });
    const a = document.createElement('a');
    a.href = URL.createObjectURL(blob); a.download = '약지도-백업.json'; a.click();
    setTimeout(() => URL.revokeObjectURL(a.href), 4000);
    toast('백업 저장 완료 · 폰 밖에도 보관하세요');
  }
  async function importBackup(file) {
    try {
      const backup = JSON.parse(await file.text());
      const imported = mmImportBackup(backup);
      if (!confirm('현재 기록을 백업 파일의 약 ' + imported.medicines.length + '개 기록으로 바꿀까요?')) return;
      imported.lastBackup = data.lastBackup;
      data = imported;
      save(); render(); closeModal(); toast('복원 완료');
    } catch (e) { toast('가져오기 실패: ' + e.message); }
  }

  function initMapGestures() {
    const wrap = $('#map-wrap'), inner = $('#map-inner');
    let startX = 0, startY = 0, startPanX = 0, startPanY = 0, moved = false, pinchDist = 0;
    wrap.addEventListener('pointerdown', e => { startX = e.clientX; startY = e.clientY; startPanX = panX; startPanY = panY; moved = false; });
    wrap.addEventListener('pointermove', e => {
      if (e.buttons !== 1) return;
      const dx = e.clientX - startX, dy = e.clientY - startY;
      if (Math.hypot(dx, dy) > 7) moved = true;
      if (moved && zoom > 1) { panX = startPanX + dx; panY = startPanY + dy; applyTransform(); }
    });
    wrap.addEventListener('touchmove', e => {
      if (e.touches.length === 2) {
        const d = Math.hypot(e.touches[0].clientX - e.touches[1].clientX, e.touches[0].clientY - e.touches[1].clientY);
        if (pinchDist) { zoom = Math.min(3, Math.max(1, zoom * d / pinchDist)); applyTransform(); }
        pinchDist = d; moved = true;
        e.preventDefault();
      }
    }, { passive: false });
    wrap.addEventListener('touchend', () => { pinchDist = 0; });
    wrap.addEventListener('click', e => {
      if (moved) { moved = false; return; }
      if (!placing) return;
      const r = inner.getBoundingClientRect();
      const x = (e.clientX - r.left) / r.width, y = (e.clientY - r.top) / r.height;
      if (x < 0 || x > 1 || y < 0 || y > 1) return;
      placing = false; $('#place-hint').hidden = true;
      if (movingPlace != null) {
        const p = mmPlaceById(data, movingPlace); movingPlace = null;
        if (p) { p.x = x; p.y = y; save(); render(); toast('장소 위치를 옮겼어요'); openPlace(p.id); }
      } else newPlaceForm(x, y);
    });
    $('#zoom-btn').onclick = () => {
      zoom = zoom === 1 ? 2 : 1; if (zoom === 1) { panX = 0; panY = 0; }
      $('#zoom-btn').textContent = zoom === 1 ? '확대' : '전체 보기';
      applyTransform();
    };
  }

  document.addEventListener('DOMContentLoaded', async () => {
    await load();
    render();
    initMapGestures();
    $('#add-btn').onclick = addChooser;
    $('#settings-btn').onclick = settingsModal;
    $('#modal-backdrop').addEventListener('click', e => { if (e.target.id === 'modal-backdrop') closeModal(); });
    if ('serviceWorker' in navigator) { try { await navigator.serviceWorker.register('sw.js'); } catch { } }
  });
}
