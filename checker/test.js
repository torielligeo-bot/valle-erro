// Prove della logica senza Firebase: node test.js
import assert from 'node:assert/strict';
import { oraRomaMs, valuta, applicaIsteresi, decidiNotifica, serie, csv, oraDmaMs, aggiornaStorico, cumulata, oreDiStorico, letturaDma, valutaPioggia, destinatariComunicazione, datiComunicazione,
  codiceColore, riassumiAllerta, decidiAvvisoAllerta, testoAllerta, dataRoma } from './lib.js';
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

// ---------- Allerte regionali ----------
assert.equal(codiceColore('V'), 0); assert.equal(codiceColore('G'), 1); assert.equal(codiceColore('A'), 2);
assert.equal(codiceColore('R'), 3); assert.equal(codiceColore('GIALLA'), 1); assert.equal(codiceColore('B'), null);
assert.equal(codiceColore(''), null); assert.equal(codiceColore('BIANCO'), null);
assert.equal(dataRoma(Date.parse('2026-12-01T23:30:00Z')), '2026-12-02'); // mezzanotte italiana

const zonaG = { codice: 'Piem-G', nome: 'Piemonte zona G (Belbo e Bormida)', ente: 'ARPA Piemonte' };
const piem = (oggi, domani) => ({ AREA: 'Piem-G', DATA_E: '2026-12-01T13:05:00', ALLERTE: [
  { IDRA: 'V', IDRO: oggi, TEMP: 'V', NEVE: 'V', VALA: 'B', MAX: oggi, DATA_I: '2026-12-01 12', DATA_F: '2026-12-01 24' },
  { IDRA: domani, IDRO: domani, TEMP: domani === 'V' ? 'V' : 'G', NEVE: 'V', VALA: 'B', MAX: domani, DATA_I: '2026-12-02 00', DATA_F: '2026-12-02 24' }] });

// Tutto verde al primo giro: nessun avviso
let ra = riassumiAllerta(piem('V', 'V'), '2026-12-01');
assert.equal(ra.max, 0); assert.equal(decidiAvvisoAllerta(undefined, ra), null);
// Esce la gialla per oggi e l'arancione per domani: avviso
const verde = ra;
ra = riassumiAllerta(piem('G', 'A'), '2026-12-01');
assert.equal(ra.max, 2); assert.equal(ra.giorni[0].max, 1); assert.equal(ra.giorni[1].rischi.IDRA, 2);
assert.equal(decidiAvvisoAllerta(verde, ra), 'nuova');
let tx = testoAllerta('nuova', ra, zonaG, '2026-12-01');
assert.equal(tx.title, 'Allerta ARANCIONE: Piemonte zona G (Belbo e Bormida)');
assert.match(tx.body, /^Oggi 01\/12: GIALLA \(idrogeologica gialla\)\nDomani 02\/12: ARANCIONE \(idrogeologica arancione, idraulica arancione, temporali gialla\)/);
assert.match(tx.body, /bollettino emesso il 01\/12 alle 13:05/);
// Stesso bollettino al giro dopo: niente
assert.equal(decidiAvvisoAllerta(ra, riassumiAllerta(piem('G', 'A'), '2026-12-01')), null);
// A mezzanotte esce "oggi": il giorno 2 è uguale, nessun nuovo avviso
const dopoMezzanotte = riassumiAllerta(piem('G', 'A'), '2026-12-02');
assert.equal(dopoMezzanotte.giorni.length, 1);
assert.equal(decidiAvvisoAllerta(ra, dopoMezzanotte), null);
// Il colore scende da arancione a giallo: avviso (cambio di colore)
assert.equal(decidiAvvisoAllerta(ra, riassumiAllerta(piem('G', 'G'), '2026-12-01')), 'nuova');
// Torna tutto verde: fine allerta, poi più niente
assert.equal(decidiAvvisoAllerta(ra, verde), 'fine');
assert.match(testoAllerta('fine', verde, zonaG, '2026-12-01').title, /^Fine allerta/);
assert.equal(decidiAvvisoAllerta(verde, verde), null);

// Liguria ora per ora: gialla dalle 14 a fine giornata
const ore = [];
for (let h = 0; h < 48; h++) {
  const d = h < 24 ? '2026-12-01' : '2026-12-02'; const hh = String(h % 24).padStart(2, '0');
  const fineD = h === 23 ? '2026-12-02' : h === 47 ? '2026-12-03' : d; const fh = String((h + 1) % 24).padStart(2, '0');
  const c = h >= 14 && h < 24 ? 'G' : 'V';
  ore.push({ IDRO: c, IDRA: 'V', TEMP: c, NEVE: 'V', VALA: '', MAX: c, DATA_I: `${d} ${hh}`, DATA_F: `${fineD} ${fh}` });
}
const lig = riassumiAllerta({ AREA: 'Lig-D', DATA_E: '2026-12-01 10:52:00+01:00', ALLERTE: ore }, '2026-12-01');
assert.equal(lig.giorni[0].dalle, '14'); assert.equal(lig.giorni[0].alle, '24'); assert.equal(lig.giorni[1].max, 0);
tx = testoAllerta('nuova', lig, { nome: 'Liguria zona D', ente: 'Regione Liguria' }, '2026-12-01');
assert.match(tx.body, /^Oggi 01\/12: GIALLA dalle 14 alle 24 \(idrogeologica gialla, temporali gialla\)\nDomani 02\/12: VERDE/);
assert.match(tx.body, /emesso il 01\/12 alle 10:52/);

console.log('Tutte le prove sono passate.');
