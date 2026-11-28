// Node 테스트: node tests/run-tests.js
const assert = require('assert');
const M = require('../app.js');
let passed = 0;
function t(name, fn) { fn(); passed++; console.log('ok -', name); }

t('장소/약 분리: 같은 장소 약 2개, 핀은 장소 단위', () => {
  const d = M.mmEmptyData();
  const p = M.mmAddPlace(d, { room: '거실', spot: 'TV장 왼쪽 서랍', x: 0.25, y: 0.36 });
  M.mmAddMedicine(d, { placeId: p.id, name: '타이레놀' });
  M.mmAddMedicine(d, { placeId: p.id, name: '밴드' });
  assert.strictEqual(d.places.length, 1);
  assert.strictEqual(M.mmMedicinesInPlace(d, p.id).length, 2);
});

t('약이 다 빠진 장소는 정리된다', () => {
  const d = M.mmEmptyData();
  const p = M.mmAddPlace(d, { spot: '서랍' });
  const m = M.mmAddMedicine(d, { placeId: p.id, name: '약' });
  d.medicines = d.medicines.filter(x => x.id !== m.id);
  assert.strictEqual(M.mmCleanupPlace(d, p.id), true);
  assert.strictEqual(d.places.length, 0);
});

t('format1 가져오기: 약 3개 -> 장소 2개로 묶임', () => {
  const d = M.mmImportFormat1([
    { name: 'A', room: '거실', spot: 'TV장', x: 0.2, y: 0.3, photoData: 'AAAA' },
    { name: 'B', room: '거실', spot: 'TV장', x: 0.2, y: 0.3 },
    { name: 'C', room: '부엌', spot: '수납장', x: 0.7, y: 0.4 },
  ]);
  assert.strictEqual(d.places.length, 2);
  assert.strictEqual(d.medicines.length, 3);
  assert.ok(d.places[0].photo.startsWith('data:image/jpeg;base64,'));
});

t('format2 내보내기->가져오기 왕복', () => {
  const d = M.mmEmptyData();
  const p = M.mmAddPlace(d, { room: '안방', spot: '화장대 서랍', photo: 'data:image/jpeg;base64,ZZZ', x: 0.5, y: 0.2 });
  M.mmAddMedicine(d, { placeId: p.id, name: '연고', expiry: '2027-01' });
  const back = M.mmImportBackup(JSON.parse(JSON.stringify(M.mmExportBackup(d))));
  assert.strictEqual(back.places.length, 1);
  assert.strictEqual(back.medicines.length, 1);
  assert.strictEqual(back.medicines[0].name, '연고');
  assert.strictEqual(back.places[0].photo, 'data:image/jpeg;base64,ZZZ');
});

t('저장 복원: localStorage가 비고 볼트에 기록이 있으면 볼트에서 복원', () => {
  const d = M.mmEmptyData();
  const p = M.mmAddPlace(d, { spot: '서랍' });
  M.mmAddMedicine(d, { placeId: p.id, name: '약' });
  const vaultRaw = JSON.stringify(d);
  assert.strictEqual(M.mmRestore(null, vaultRaw), vaultRaw);
  assert.strictEqual(M.mmRestore(JSON.stringify(M.mmEmptyData()), vaultRaw), vaultRaw);
  assert.strictEqual(M.mmRestore(vaultRaw, null), vaultRaw);
  assert.strictEqual(M.mmRestore(null, null), null);
});

console.log('\n' + passed + ' tests passed');
