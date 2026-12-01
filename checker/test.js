// Prove della logica senza Firebase: node test.js
import assert from 'node:assert/strict';
import { oraRomaMs, valuta, applicaIsteresi, decidiNotifica, serie, csv, oraDmaMs, aggiornaStorico, cumulata, oreDiStorico, letturaDma, valutaPioggia, destinatariComunicazione, datiComunicazione } from './lib.js';
import { STAZIONI_DEFAULT } from './stazioni-default.js';

// Orari italiani: inverno +1, estate +2
assert.equal(new Date(oraRomaMs('2026-12-01 08:00')).toISOString(), '2026-12-01T07:00:00.000Z');
assert.equal(new Date(oraRomaMs('2026-07-01 08:00')).toISOString(), '2026-07-01T06:00:00.000Z');
assert.equal(oraRomaMs('rotto'), null);

function file(tempi, campi) { return { DATI: { DATA_ORA: tempi, ...campi } }; }
const tempi = ['2026-12-01 06:00', '2026-12-01 06:30', '2026-12-01 07:00', '2026-12-01 07:30', '2026-12-01 08:00'];
const ora = oraRomaMs('2026-12-01 08:10');
const cartosio = STAZIONI_DEFAULT.find((s) => s.id === 'PIE_284');

// Livello normale, ultimo valore null ignorato
let r = valuta(cartosio, file(tempi, { I: [-0.85, -0.86, -0.86, -0.86, null] }), ora);
assert.equal(r.livello, 0); assert.equal(r.valore, -0.86); assert.equal(r.muta, false);
assert.equal(serie(file(tempi, { I: [1, null, 2, 'x', 3] }), 'I').length, 3);

// Preallarme
r = valuta(cartosio, file(tempi, { I: [1.0, 1.5, 2.0, 2.3, 2.45] }), ora);
assert.equal(r.livello, 2); assert.equal(r.soglia, 2.4);

// Crescita rapida sotto soglia: +60 cm in un'ora
r = valuta(cartosio, file(tempi, { I: [0.2, 0.4, 0.6, 0.9, 1.2] }), ora);
assert.equal(r.livello, 1); assert.match(r.motivo, /Crescita rapida/);

// Stazione muta: dato vecchio di 3 ore
r = valuta(cartosio, file(tempi, { I: [0, 0, 0, 0, 0] }), ora + 3 * 3600000);
assert.equal(r.muta, true);

// Pluviometro: vale la finestra peggiore
const sassello = STAZIONI_DEFAULT.find((s) => s.id === 'LIG_SASSL');
r = valuta(sassello, file(tempi, { P_1H: [0, 0, 5, 10, 22], P_3H: [0, 0, 5, 20, 75], P_24H: [10, 20, 30, 40, 90] }), ora);
assert.equal(r.livello, 2); assert.equal(r.chiave, 'P_3H');

// Isteresi: scende solo dopo 30 minuti sotto soglia
let st = applicaIsteresi({ livello: 0 }, { level: 2 }, ora, 30);
assert.equal(st.livello, 2); assert.equal(st.lowerSince, ora);
st = applicaIsteresi({ livello: 0 }, { level: 2, lowerSince: ora }, ora + 31 * 60000, 30);
assert.equal(st.livello, 0); assert.equal(st.lowerSince, null);
st = applicaIsteresi({ livello: 3 }, { level: 1, lowerSince: ora }, ora, 30);
assert.equal(st.livello, 3);

assert.equal(decidiNotifica(0, 1), 'allarme');
assert.equal(decidiNotifica(1, 3), 'allarme');
assert.equal(decidiNotifica(3, 3), null);
assert.equal(decidiNotifica(2, 1), null);
assert.equal(decidiNotifica(2, 0), 'rientro');

assert.equal(csv([{ a: 'x;y', b: 1 }], ['a', 'b']), 'a;b\n"x;y";1');
// Dati Meteo Asti: formati dell'ora
const rif = oraRomaMs('2026-12-01 12:39');
assert.equal(oraDmaMs('2026-12-01 12:39:50'), rif);
assert.equal(oraDmaMs('01-12-2026 12:39'), rif);
assert.equal(oraDmaMs('01/12/2026 12:39'), rif);
assert.equal(oraDmaMs('01/12/26 12:39'), rif);
assert.equal(oraDmaMs(''), null);
const l = letturaDma({ active: true, latest_values: { system: { timestamp: '01/12/2026 12:39' }, rain: { today: '0.4', intensity: { current: '1,2' } } } });
assert.equal(l.oggi, 0.4); assert.equal(l.intensita, 1.2); assert.equal(l.t, rif);

// Cumulate dal totale giornaliero, con azzeramento a mezzanotte
const h0 = oraRomaMs('2026-12-01 20:00');
let st2 = [];
[0, 2, 5, 9, 14, 20, 26, 30, 0.5, 3].forEach((r, i) => { st2 = aggiornaStorico(st2, h0 + i * 1800000, r); });
st2 = aggiornaStorico(st2, h0 + 9 * 1800000, 3); // lettura doppia ignorata
assert.equal(st2.length, 10);
const fine = st2[st2.length - 1].t;
assert.equal(cumulata(st2, 1, fine), 3);
assert.equal(cumulata(st2, 3, fine), 24);
assert.equal(oreDiStorico(st2), 4.5);
const sas = STAZIONI_DEFAULT.find((s) => s.id === 'DMA_giusvalla');
const vp = valutaPioggia(sas, { P_1H: 3, P_3H: 45 }, fine, fine);
assert.equal(vp.livello, 1); assert.equal(vp.chiave, 'P_3H'); assert.equal(vp.muta, false);
// Lo storico tiene al massimo 25 ore
let lungo = [];
for (let i = 0; i < 400; i++) lungo = aggiornaStorico(lungo, h0 + i * 300000, i / 10);
assert.ok(lungo.length <= 301);

// Comunicazioni: a tutti, a utenti scelti, mai a chi non è approvato
const ut = [
  { uid: 'a', status: 'approved', fcmToken: 't1' },
  { uid: 'b', status: 'approved' },
  { uid: 'c', status: 'pending', fcmToken: 't3' },
  { uid: 'd', status: 'rejected', fcmToken: 't4' },
  { uid: 'e', status: 'approved', fcmToken: 't5', alarmsEnabled: false },
];
let dc = destinatariComunicazione({ to: ['*'] }, ut);
assert.deepEqual(dc.previsti.map((u) => u.uid), ['a', 'b', 'e']);
assert.deepEqual(dc.raggiungibili.map((u) => u.uid), ['a', 'e']);
dc = destinatariComunicazione({ to: ['b', 'c', 'e'] }, ut);
assert.deepEqual(dc.previsti.map((u) => u.uid), ['b', 'e']);
assert.deepEqual(dc.raggiungibili.map((u) => u.uid), ['e']);
assert.equal(destinatariComunicazione({}, ut).previsti.length, 0);
const dm = datiComunicazione('m1', { title: 'Riunione', body: 'x'.repeat(5000), urgent: true, confirm: false, createdAt: 5 });
assert.equal(dm.type, 'message'); assert.equal(dm.urgent, '1'); assert.equal(dm.confirm, '0');
assert.equal(dm.body.length, 1500); assert.equal(dm.createdAt, '5');
assert.ok(Object.values(dm).every((v) => typeof v === 'string'));

console.log('Tutte le prove sono passate.');
