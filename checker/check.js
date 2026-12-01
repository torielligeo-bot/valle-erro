// Servizio di controllo dell'app Valle Erro.
// Gira ogni 5 minuti su GitHub Actions: legge le stazioni da Meteo 3R, confronta con le soglie
// salvate su Firestore e manda le notifiche push agli utenti approvati.

import admin from 'firebase-admin';
import { STAZIONI_DEFAULT, rete, fonte } from './stazioni-default.js';
import {
  LIVELLI, valuta, applicaIsteresi, decidiNotifica, scaricaStazione, formatOra, fmt, csv,
  scaricaDma, letturaDma, aggiornaStorico, cumulata, oreDiStorico, valutaPioggia,
  destinatariComunicazione, datiComunicazione,
  scaricaMeteo3r, riassumiAllerta, decidiAvvisoAllerta, testoAllerta, dataRoma, NOMI_COLORE,
} from './lib.js';

const VERSIONE = '1.3.0';
let datiDma = null; // scaricati una volta per giro, solo se serve
const SUPER_ADMIN = (process.env.SUPER_ADMIN_EMAIL || 'torielli.geo@gmail.com').toLowerCase();
const TTL_ALLARME_MS = 6 * 3600 * 1000; // chi è senza campo lo riceve appena torna la linea, fino a 6 ore
const TTL_COMUNICAZIONE_MS = 24 * 3600 * 1000;
// Zone di allerta dei bollettini regionali che riguardano la valle Erro
const ZONE_ALLERTA = [
  { codice: 'Piem-G', nome: 'Piemonte zona G (Belbo e Bormida)', ente: 'ARPA Piemonte' },
  { codice: 'Lig-D', nome: 'Liguria zona D (bacini padani di ponente)', ente: 'Regione Liguria' },
];

if (!process.env.FIREBASE_SERVICE_ACCOUNT) {
  console.error('Manca il secret FIREBASE_SERVICE_ACCOUNT');
  process.exit(1);
}
admin.initializeApp({ credential: admin.credential.cert(JSON.parse(process.env.FIREBASE_SERVICE_ACCOUNT)) });
const db = admin.firestore();
const now = Date.now();

async function main() {
  const t0 = Date.now();
  await seedSeVuoto();
  const config = (await db.doc('config/app').get()).data() || {};
  const utenti = (await db.collection('users').get()).docs.map((d) => ({ uid: d.id, ...d.data() }));
  const destinatari = utenti.filter((u) => u.status === 'approved' && u.alarmsEnabled !== false && u.fcmToken);
  const amministratori = utenti.filter((u) => u.fcmToken && (u.role === 'admin' || (u.email || '').toLowerCase() === SUPER_ADMIN));

  const stazioniSnap = await db.collection('stations').where('enabled', '==', true).get();
  if (stazioniSnap.docs.some((d) => fonte({ id: d.id, ...d.data() }) === 'DMA')) {
    try { datiDma = await scaricaDma(); } catch (e) { console.error(`Dati Meteo Asti non raggiungibile: ${e.message}`); }
  }
  let ok = 0; let errori = 0;
  for (const doc of stazioniSnap.docs) {
    const st = { id: doc.id, ...doc.data() };
    try {
      await controllaStazione(st, destinatari, amministratori);
      ok++;
    } catch (e) {
      errori++;
      console.error(`Errore su ${st.id}: ${e.message}`);
      await doc.ref.set({ state: { ...(st.state || {}), errore: e.message, updated: now } }, { merge: true });
    }
  }

  await nuoveRegistrazioni(utenti, amministratori);
  await richiesteDaApp(destinatari);
  // Le allerte regionali diventano comunicazioni automatiche, spedite subito sotto
  await allerteRegionali();
  // Un problema con le comunicazioni non deve fermare il controllo delle stazioni
  try { await comunicazioni(utenti); } catch (e) { console.error(`Errore nell'invio delle comunicazioni: ${e.message}`); }
  await backupSettimanale(config, utenti);

  await db.doc('status/checker').set({
    lastRun: now, durationMs: Date.now() - t0, stationsOk: ok, stationsFail: errori,
    version: VERSIONE, recipients: destinatari.length,
  });
  console.log(`Fatto: ${ok} stazioni lette, ${errori} errori, ${destinatari.length} destinatari attivi.`);
}

// Carica le stazioni di partenza che mancano (al primo avvio tutte, poi solo quelle nuove).
// Quelle già presenti non vengono toccate, così le soglie cambiate dall'app restano.
async function seedSeVuoto() {
  const esistenti = new Set((await db.collection('stations').select().get()).docs.map((d) => d.id));
  const cancellate = new Set((await db.doc('config/app').get()).data()?.stazioniEliminate || []);
  const mancanti = STAZIONI_DEFAULT.filter((s) => !esistenti.has(s.id) && !cancellate.has(s.id));
  if (!mancanti.length) return;
  console.log(`Carico ${mancanti.length} stazioni di partenza.`);
  const batch = db.batch();
  for (const s of mancanti) {
    const { id, ...resto } = s;
    batch.set(db.doc(`stations/${id}`), {
      ...resto, rete: rete(id), codice: id.slice(id.indexOf('_') + 1), fonte: fonte(s), mutaMin: 120, isteresiMin: 30,
      state: { level: 0 },
    });
  }
  batch.set(db.doc('config/app'), { superAdmin: SUPER_ADMIN, createdAt: now }, { merge: true });
  await batch.commit();
}

async function controllaStazione(st, destinatari, amministratori) {
  const prec = st.state || {};
  let grezzo;
  let storico = null;
  if (fonte(st) === 'DMA') {
    if (!datiDma) throw new Error('Dati Meteo Asti non disponibile');
    const raw = datiDma.get(String(st.dmaId));
    if (!raw) throw new Error(`Stazione ${st.dmaId} non trovata in Dati Meteo Asti`);
    const l = letturaDma(raw);
    storico = aggiornaStorico(prec.hist, l.t, l.oggi);
    const fine = storico.length ? storico[storico.length - 1].t : now;
    const ore = oreDiStorico(storico);
    const valori = { P_1H: cumulata(storico, 1, fine), P_3H: cumulata(storico, 3, fine), P_24H: cumulata(storico, 24, fine) };
    if (ore < 3) delete valori.P_3H;
    if (ore < 24) delete valori.P_24H;
    if (l.intensita != null) valori.INT = l.intensita;
    grezzo = valutaPioggia(st, valori, l.t, now, ore < 24 ? ' (storico ancora parziale)' : '');
    if (!l.attiva) grezzo.muta = true;
  } else {
    const file = await scaricaStazione(st.id);
    grezzo = valuta(st, file, now);
  }
  const { livello, lowerSince } = applicaIsteresi(grezzo, prec, now, st.isteresiMin ?? 30);
  const stato = {
    level: livello, value: grezzo.valore ?? null, unit: grezzo.unita ?? null, key: grezzo.chiave ?? null,
    values: grezzo.valori ?? null, dataTime: grezzo.oraDato ?? null, trend: grezzo.tendenza ?? null,
    threshold: grezzo.soglia ?? null, reason: grezzo.motivo || '', muta: !!grezzo.muta,
    lowerSince, updated: now, errore: null,
    lastAlarmId: prec.lastAlarmId ?? null, mutaNotified: prec.mutaNotified ?? false,
  };
  if (storico) stato.hist = storico;

  const azione = decidiNotifica(prec.level ?? 0, livello);
  if (azione === 'allarme') {
    const ref = db.collection('alarms').doc();
    stato.lastAlarmId = ref.id;
    const allarme = {
      stationId: st.id, stationName: st.nome, comune: st.comune || '', level: livello, label: LIVELLI[livello],
      value: grezzo.valore ?? null, unit: grezzo.unita, threshold: grezzo.soglia ?? null, reason: grezzo.motivo,
      trend: grezzo.tendenza ?? null, dataTime: grezzo.oraDato, createdAt: now, sentTo: destinatari.length, test: false,
    };
    await ref.set(allarme);
    await inviaAllarme(ref.id, allarme, destinatari);
    console.log(`ALLARME ${st.nome}: ${LIVELLI[livello]} (${fmt(grezzo.valore)} ${grezzo.unita})`);
  } else if (azione === 'rientro') {
    await inviaInfo(destinatari, `${st.nome}: rientro sotto soglia`,
      `Valore attuale ${fmt(grezzo.valore)} ${grezzo.unita} (dato delle ${formatOra(grezzo.oraDato)}).`);
  }

  // Stazione muta: avvisa solo gli amministratori, una volta
  if (stato.muta && !prec.mutaNotified) {
    stato.mutaNotified = true;
    await inviaInfo(amministratori, `Stazione muta: ${st.nome}`,
      grezzo.oraDato ? `Ultimo dato alle ${formatOra(grezzo.oraDato)}.` : 'Nessun dato disponibile.');
  } else if (!stato.muta) {
    stato.mutaNotified = false;
  }

  await db.doc(`stations/${st.id}`).set({ state: stato }, { merge: true });
}

async function inviaAllarme(alarmId, a, destinatari) {
  const data = {
    type: 'alarm', alarmId, stationId: a.stationId, stationName: a.stationName, comune: a.comune,
    level: String(a.level), label: a.label, value: a.value == null ? '' : String(a.value), unit: a.unit || '',
    threshold: a.threshold == null ? '' : String(a.threshold), reason: a.reason || '',
    trend: a.trend == null ? '' : String(a.trend), dataTime: String(a.dataTime || ''), test: a.test ? '1' : '0',
  };
  await invia(destinatari, data, TTL_ALLARME_MS);
}

async function inviaInfo(utenti, titolo, testo) {
  await invia(utenti, { type: 'info', title: titolo, body: testo }, 3 * 3600 * 1000);
}

async function invia(utenti, data, ttl) {
  const conToken = utenti.filter((u) => u.fcmToken);
  if (!conToken.length) return;
  const res = await admin.messaging().sendEach(conToken.map((u) => ({
    token: u.fcmToken, data, android: { priority: 'high', ttl },
  })));
  // Token non più validi (app disinstallata): li tolgo
  await Promise.all(res.responses.map(async (r, i) => {
    if (r.success) return;
    const code = r.error?.code || '';
    console.warn(`Invio fallito a ${conToken[i].nome || conToken[i].uid}: ${code}`);
    if (code.includes('registration-token-not-registered') || code.includes('invalid-registration-token')) {
      await db.doc(`users/${conToken[i].uid}`).update({ fcmToken: admin.firestore.FieldValue.delete() });
    }
  }));
}

async function nuoveRegistrazioni(utenti, amministratori) {
  for (const u of utenti.filter((x) => x.status === 'pending' && !x.adminNotified)) {
    await inviaInfo(amministratori, 'Nuova richiesta di accesso',
      `${u.nome || ''} ${u.cognome || ''} (${u.comune || 'comune non indicato'}, ${u.ruolo || 'ruolo non indicato'}). Approva dal pannello amministratore.`);
    await db.doc(`users/${u.uid}`).update({ adminNotified: true });
  }
}

// Richieste dall'app: per ora solo "prova allarme a tutti"
async function richiesteDaApp(destinatari) {
  const snap = await db.collection('requests').get();
  for (const doc of snap.docs) {
    const r = doc.data();
    if (r.type === 'test-all') {
      const ref = db.collection('alarms').doc();
      const a = {
        stationId: 'TEST', stationName: 'Prova di allarme', comune: '', level: 1, label: 'PROVA',
        value: null, unit: '', threshold: null, reason: 'Prova inviata dal pannello amministratore. Premi Ricevuto.',
        trend: null, dataTime: now, createdAt: now, sentTo: destinatari.length, test: true, by: r.by || '',
      };
      await ref.set(a);
      await inviaAllarme(ref.id, a, destinatari);
      console.log(`Prova di allarme inviata a ${destinatari.length} persone.`);
    }
    await doc.ref.delete();
  }
}

// Bollettini di allerta di Piemonte (zona G) e Liguria (zona D): avviso a tutti quando esce
// un colore oltre il verde o il colore cambia, e quando l'allerta finisce.
async function allerteRegionali() {
  const oggi = dataRoma(now);
  for (const zona of ZONE_ALLERTA) {
    try {
      const file = await scaricaMeteo3r(`aree/area_${zona.codice}_allerta.json`);
      const r = riassumiAllerta(file, oggi);
      if (!r.giorni.length) throw new Error('bollettino senza giorni validi');
      const ref = db.doc(`allerte/${zona.codice}`);
      const prec = (await ref.get()).data();
      const azione = decidiAvvisoAllerta(prec, r);
      if (azione) {
        const { title, body } = testoAllerta(azione, r, zona, oggi);
        await db.collection('messages').add({
          title, body, to: ['*'], confirm: azione === 'nuova', urgent: azione === 'nuova' && r.max >= 2,
          by: 'sistema', byName: 'Allerta automatica', createdAt: Date.now(), status: 'pending',
          auto: true, zona: zona.codice, colore: NOMI_COLORE[r.max],
        });
        console.log(`Allerta ${zona.codice}: ${azione === 'fine' ? 'fine allerta' : NOMI_COLORE[r.max]}, avviso in partenza.`);
      }
      await ref.set({ area: zona.codice, nome: zona.nome, max: r.max, colore: NOMI_COLORE[r.max], giorni: r.giorni, emissione: r.emissione, updated: now });
    } catch (e) {
      console.error(`Allerta ${zona.codice} non letta: ${e.message}`);
    }
  }
}

// Comunicazioni scritte dagli amministratori nell'app: le spedisco al primo giro utile
async function comunicazioni(utenti) {
  const snap = await db.collection('messages').where('status', '==', 'pending').get();
  for (const doc of snap.docs) {
    const msg = doc.data();
    // Segno subito "in invio": se il giro si interrompe a metà non la rispedisco due volte
    await doc.ref.update({ status: 'sending' });
    const { previsti, raggiungibili } = destinatariComunicazione(msg, utenti);
    await invia(raggiungibili, datiComunicazione(doc.id, msg), TTL_COMUNICAZIONE_MS);
    await doc.ref.update({
      status: 'sent', sentAt: Date.now(), sentTo: raggiungibili.length,
      recipientUids: previsti.map((u) => u.uid),
      unreachableUids: previsti.filter((u) => !u.fcmToken).map((u) => u.uid),
    });
    console.log(`Comunicazione "${msg.title || ''}" inviata a ${raggiungibili.length} di ${previsti.length} destinatari.`);
  }
}

async function backupSettimanale(config, utenti) {
  const forzato = process.env.FORCE_BACKUP === 'true';
  const settimana = 7 * 24 * 3600 * 1000;
  if (!forzato && config.lastBackup && now - config.lastBackup < settimana) return;
  if (!process.env.SMTP_USER || !process.env.SMTP_PASS) {
    if (forzato) console.warn('Backup richiesto ma mancano SMTP_USER e SMTP_PASS.');
    return;
  }
  const stazioni = (await db.collection('stations').get()).docs.map((d) => ({ id: d.id, ...d.data() }));
  const allarmi = (await db.collection('alarms').orderBy('createdAt', 'desc').limit(500).get())
    .docs.map((d) => ({ id: d.id, ...d.data() }));
  const backup = { app: 'Valle Erro', creato: new Date(now).toISOString(), config, stazioni, utenti, allarmi };
  const giorno = new Date(now).toISOString().slice(0, 10);
  const { default: nodemailer } = await import('nodemailer');
  const tr = nodemailer.createTransport({
    host: process.env.SMTP_HOST || 'smtp.gmail.com', port: Number(process.env.SMTP_PORT || 465), secure: true,
    auth: { user: process.env.SMTP_USER, pass: process.env.SMTP_PASS },
  });
  await tr.sendMail({
    from: `Valle Erro <${process.env.SMTP_USER}>`,
    to: process.env.BACKUP_TO || SUPER_ADMIN,
    subject: `Backup app Valle Erro - ${giorno}`,
    text: `Backup automatico dell'app Valle Erro.\n\nStazioni: ${stazioni.length}\nUtenti: ${utenti.length}\nAllarmi salvati: ${allarmi.length}\n\nIl file JSON si ripristina dall'app: Amministrazione > Backup > Ripristina.`,
    attachments: [
      { filename: `valle-erro-backup-${giorno}.json`, content: JSON.stringify(backup, null, 2) },
      { filename: `valle-erro-utenti-${giorno}.csv`,
        content: csv(utenti, ['nome', 'cognome', 'telefono', 'email', 'comune', 'ruolo', 'status', 'role', 'alarmsEnabled']) },
    ],
  });
  await db.doc('config/app').set({ lastBackup: now }, { merge: true });
  console.log('Backup inviato per email.');
}

main().then(() => process.exit(0)).catch((e) => { console.error(e); process.exit(1); });
