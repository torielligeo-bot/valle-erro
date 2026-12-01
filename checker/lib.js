// Logica pura del controllo soglie: lettura dei file Meteo 3R e calcolo dei livelli.
// Nessun accesso a Firebase qui, così si può provare con node test.js.

export const HOSTS = [
  'https://staticm3r.arpa.piemonte.it/meteo3r_production/',
  'https://www.meteo3r.it/dati/',
];

export const LIVELLI = ['Normale', 'Attenzione', 'Preallarme', 'Allarme'];
export const CHIAVI_PIOGGIA = ['P_1H', 'P_3H', 'P_24H'];
const ETICHETTA_PIOGGIA = { P_1H: '1 ora', P_3H: '3 ore', P_24H: '24 ore' };

// ---------- Orari: Meteo 3R scrive l'ora italiana senza fuso ("2026-12-01 07:30") ----------

function offsetRomaMin(date) {
  const p = new Intl.DateTimeFormat('en-US', {
    timeZone: 'Europe/Rome', hourCycle: 'h23', year: 'numeric', month: '2-digit',
    day: '2-digit', hour: '2-digit', minute: '2-digit',
  }).formatToParts(date);
  const g = (k) => Number(p.find((x) => x.type === k).value);
  const comeUtc = Date.UTC(g('year'), g('month') - 1, g('day'), g('hour'), g('minute'));
  return Math.round((comeUtc - date.getTime()) / 60000);
}

export function oraRomaMs(testo) {
  const m = /^(\d{4})-(\d{2})-(\d{2}) (\d{2}):(\d{2})$/.exec(String(testo).trim());
  if (!m) return null;
  const [Y, M, D, h, mi] = m.slice(1).map(Number);
  const base = Date.UTC(Y, M - 1, D, h, mi);
  let utc = base;
  for (let i = 0; i < 2; i++) utc = base - offsetRomaMin(new Date(utc)) * 60000;
  return utc;
}

export function formatOra(ms) {
  return new Intl.DateTimeFormat('it-IT', {
    timeZone: 'Europe/Rome', day: '2-digit', month: '2-digit', hour: '2-digit', minute: '2-digit',
  }).format(new Date(ms));
}

// ---------- Lettura file stazione ----------

export function serie(file, chiave) {
  const dati = file?.DATI || {};
  const tempi = Array.isArray(dati.DATA_ORA) ? dati.DATA_ORA : [];
  const valori = Array.isArray(dati[chiave]) ? dati[chiave] : [];
  const out = [];
  for (let i = 0; i < Math.min(tempi.length, valori.length); i++) {
    const v = valori[i];
    const t = oraRomaMs(tempi[i]);
    if (t != null && typeof v === 'number' && Number.isFinite(v)) out.push({ t, v });
  }
  return out;
}

export function ultimo(s) { return s.length ? s[s.length - 1] : null; }

// Valore più vicino a un istante, entro una tolleranza.
export function valoreA(s, t, tolleranzaMin = 20) {
  let best = null;
  for (const p of s) {
    const d = Math.abs(p.t - t);
    if (d <= tolleranzaMin * 60000 && (!best || d < Math.abs(best.t - t))) best = p;
  }
  return best;
}

function livelloDaSoglie(valore, soglie) {
  if (valore == null || !Array.isArray(soglie)) return 0;
  let l = 0;
  soglie.forEach((s, i) => { if (typeof s === 'number' && valore >= s) l = Math.max(l, i + 1); });
  return l;
}

// ---------- Valutazione di una stazione ----------
// Restituisce lo stato grezzo (senza isteresi): livello, valore, motivo, ora del dato.

export function valuta(stazione, file, oraMs = Date.now()) {
  const mutaMin = stazione.mutaMin ?? 120;
  if (stazione.tipo === 'I') {
    const s = serie(file, 'I');
    const u = ultimo(s);
    if (!u) return { livello: 0, muta: true, motivo: 'Nessun dato di livello' };
    let livello = livelloDaSoglie(u.v, stazione.soglie);
    let motivo = livello ? `Livello ${fmt(u.v)} m oltre la soglia ${LIVELLI[livello].toLowerCase()} (${fmt(stazione.soglie[livello - 1])} m)` : '';
    let tendenza = null;
    const prima = valoreA(s, u.t - 3600000);
    if (prima) {
      tendenza = Math.round((u.v - prima.v) * 100); // cm/ora
      if (stazione.crescita && tendenza >= stazione.crescita && livello === 0) {
        livello = 1;
        motivo = `Crescita rapida: +${tendenza} cm in un'ora`;
      }
    }
    return {
      livello, valore: u.v, unita: 'm', chiave: 'I', oraDato: u.t, tendenza,
      soglia: livello ? (stazione.soglie?.[livello - 1] ?? null) : null,
      muta: oraMs - u.t > mutaMin * 60000, motivo,
    };
  }

  // Pluviometro: vale la peggiore delle tre finestre
  let oraDato = null;
  const valori = {};
  for (const k of CHIAVI_PIOGGIA) {
    const u = ultimo(serie(file, k));
    if (!u) continue;
    valori[k] = u.v;
    oraDato = Math.max(oraDato ?? 0, u.t);
  }
  if (oraDato == null) return { livello: 0, muta: true, motivo: 'Nessun dato di pioggia' };
  return valutaPioggia(stazione, valori, oraDato, oraMs);
}

// ---------- Isteresi: si sale subito, si scende solo dopo N minuti sotto soglia ----------

export function applicaIsteresi(grezzo, statoPrec = {}, oraMs = Date.now(), minuti = 30) {
  const prec = statoPrec.level ?? 0;
  let livello = grezzo.livello;
  let lowerSince = null;
  if (livello < prec) {
    lowerSince = statoPrec.lowerSince ?? oraMs;
    if (oraMs - lowerSince < minuti * 60000) livello = prec;
    else lowerSince = null;
  }
  return { livello, lowerSince };
}

// Cosa notificare passando da uno stato all'altro
export function decidiNotifica(prec, nuovo) {
  if (nuovo > prec && nuovo > 0) return 'allarme';
  if (nuovo === 0 && prec > 0) return 'rientro';
  return null;
}

export function fmt(v) {
  if (v == null) return '-';
  return Number(v).toLocaleString('it-IT', { maximumFractionDigits: 2 });
}

// ---------- Download ----------

export async function scaricaStazione(id, timeoutMs = 15000) {
  return scaricaMeteo3r(`misure/misure_${id}.json`, timeoutMs);
}

/** Scarica un file JSON da Meteo 3R, provando i due server. */
export async function scaricaMeteo3r(percorso, timeoutMs = 15000) {
  let ultimoErrore;
  for (const host of HOSTS) {
    try {
      const ctrl = new AbortController();
      const timer = setTimeout(() => ctrl.abort(), timeoutMs);
      const r = await fetch(`${host}${percorso}`, {
        signal: ctrl.signal,
        headers: { 'User-Agent': 'ValleErro-allerta (AVOPC Acqui Terme)' },
      });
      clearTimeout(timer);
      if (!r.ok) throw new Error(`HTTP ${r.status} da ${host}`);
      return await r.json();
    } catch (e) {
      ultimoErrore = e;
    }
  }
  throw ultimoErrore;
}

export function csv(righe, colonne) {
  const esc = (v) => {
    const s = v == null ? '' : String(v);
    return /[";\n]/.test(s) ? `"${s.replace(/"/g, '""')}"` : s;
  };
  return [colonne.join(';'), ...righe.map((r) => colonne.map((c) => esc(r[c])).join(';'))].join('\n');
}

// ---------- Rete Dati Meteo Asti (stazioni amatoriali, dati ogni pochi minuti) ----------
// L'endpoint restituisce per ogni stazione la pioggia "di oggi" (si azzera a mezzanotte).
// Le cumulate su 1, 3 e 24 ore le ricavo dallo storico che il servizio salva a ogni giro.

export const DMA_URL = 'https://maps.datimeteoasti.it/api/mapStations';

export async function scaricaDma(timeoutMs = 20000) {
  const ctrl = new AbortController();
  const timer = setTimeout(() => ctrl.abort(), timeoutMs);
  try {
    const r = await fetch(DMA_URL, {
      signal: ctrl.signal,
      headers: { 'User-Agent': 'ValleErro-allerta (AVOPC Acqui Terme)' },
    });
    if (!r.ok) throw new Error(`HTTP ${r.status} da Dati Meteo Asti`);
    const j = await r.json();
    const mappa = new Map();
    for (const s of j?.markers?.data || []) mappa.set(String(s.id), s);
    return mappa;
  } finally {
    clearTimeout(timer);
  }
}

// Le stazioni scrivono l'ora in formati diversi: li porto tutti a "YYYY-MM-DD HH:MM"
export function oraDmaMs(testo) {
  const t = String(testo || '').trim();
  let m = /^(\d{4})-(\d{2})-(\d{2})[ T](\d{1,2}):(\d{2})/.exec(t);
  if (m) return oraRomaMs(`${m[1]}-${m[2]}-${m[3]} ${m[4].padStart(2, '0')}:${m[5]}`);
  m = /^(\d{1,2})[-/](\d{1,2})[-/](\d{2,4})[ T](\d{1,2}):(\d{2})/.exec(t);
  if (m) {
    const anno = m[3].length === 2 ? `20${m[3]}` : m[3];
    return oraRomaMs(`${anno}-${m[2].padStart(2, '0')}-${m[1].padStart(2, '0')} ${m[4].padStart(2, '0')}:${m[5]}`);
  }
  return null;
}

function num(v) {
  const n = parseFloat(String(v ?? '').replace(',', '.'));
  return Number.isFinite(n) ? n : null;
}

// Aggiunge la lettura allo storico (massimo 25 ore) e restituisce il nuovo storico
export function aggiornaStorico(storico = [], t, oggi) {
  const out = (storico || []).filter((p) => p && typeof p.t === 'number');
  if (t != null && oggi != null && !out.some((p) => p.t === t)) out.push({ t, r: oggi });
  out.sort((a, b) => a.t - b.t);
  const limite = (t ?? Date.now()) - 25 * 3600000;
  return out.filter((p) => p.t >= limite);
}

// Pioggia caduta nelle ultime "ore" sommando gli incrementi del totale giornaliero
export function cumulata(storico, ore, finoA) {
  const inizio = finoA - ore * 3600000;
  let somma = 0;
  for (let i = 1; i < storico.length; i++) {
    const a = storico[i - 1]; const b = storico[i];
    if (b.t <= inizio || b.t > finoA) continue;
    const inc = b.r >= a.r ? b.r - a.r : b.r; // dopo mezzanotte il totale riparte da zero
    somma += inc;
  }
  return Math.round(somma * 10) / 10;
}

// Copertura dello storico in ore: le cumulate su finestre più lunghe sono incomplete
export function oreDiStorico(storico) {
  if (storico.length < 2) return 0;
  return (storico[storico.length - 1].t - storico[0].t) / 3600000;
}

export function letturaDma(s) {
  const lv = s?.latest_values || {};
  return {
    t: oraDmaMs(lv.system?.timestamp),
    oggi: num(lv.rain?.today),
    intensita: num(lv.rain?.intensity?.current),
    attiva: s?.active !== false,
  };
}

export function valutaPioggia(stazione, valori, oraDato, oraMs = Date.now(), nota = '') {
  const mutaMin = stazione.mutaMin ?? 120;
  let peggiore = { livello: 0 };
  for (const k of CHIAVI_PIOGGIA) {
    const v = valori[k];
    if (v == null) continue;
    const l = livelloDaSoglie(v, stazione.pioggia?.[k]);
    if (l > peggiore.livello) {
      peggiore = {
        livello: l, valore: v, chiave: k, soglia: stazione.pioggia[k][l - 1],
        motivo: `Pioggia ${fmt(v)} mm in ${ETICHETTA_PIOGGIA[k]} oltre la soglia ${LIVELLI[l].toLowerCase()}${nota}`,
      };
    }
  }
  const chiave = peggiore.chiave || 'P_1H';
  return {
    livello: peggiore.livello, valore: peggiore.valore ?? valori[chiave] ?? null, unita: 'mm',
    chiave, valori, oraDato, soglia: peggiore.soglia ?? null, tendenza: null,
    muta: oraDato == null || oraMs - oraDato > mutaMin * 60000, motivo: peggiore.motivo || '',
  };
}

// ---------- Comunicazioni dell'amministratore ----------

export const MAX_TESTO_COMUNICAZIONE = 1500;

/**
 * A chi va una comunicazione. `to` è ['*'] per tutti gli utenti approvati, oppure l'elenco degli uid scelti.
 * Restituisce gli utenti previsti (approvati) e, tra questi, quelli raggiungibili (con telefono registrato).
 * Chi ha spento gli allarmi riceve comunque le comunicazioni: sul telefono quelle urgenti diventano normali.
 */
export function destinatariComunicazione(msg, utenti) {
  const to = Array.isArray(msg?.to) ? msg.to : [];
  const tutti = to.includes('*');
  const previsti = utenti.filter((u) => u.status === 'approved' && (tutti || to.includes(u.uid)));
  return { previsti, raggiungibili: previsti.filter((u) => u.fcmToken) };
}

/** Dati della notifica push (FCM accetta solo stringhe, massimo 4 KB in tutto). */
export function datiComunicazione(id, msg) {
  return {
    type: 'message', messageId: id,
    title: String(msg.title || 'Comunicazione').slice(0, 120),
    body: String(msg.body || '').slice(0, MAX_TESTO_COMUNICAZIONE),
    urgent: msg.urgent ? '1' : '0', confirm: msg.confirm ? '1' : '0',
    from: String(msg.byName || '').slice(0, 80), createdAt: String(msg.createdAt || ''),
  };
}

// ---------- Allerte regionali (bollettini di Piemonte e Liguria, letti da Meteo 3R) ----------

export const NOMI_COLORE = ['VERDE', 'GIALLA', 'ARANCIONE', 'ROSSA'];
export const RISCHI_ALLERTA = { IDRO: 'idrogeologica', IDRA: 'idraulica', TEMP: 'temporali', NEVE: 'neve', VALA: 'valanghe' };

/** V/G/A/R (o il nome per esteso) -> 0..3. Bianco, vuoto o sconosciuto -> null. */
export function codiceColore(x) {
  const t = String(x ?? '').trim().toUpperCase();
  if (!t) return null;
  const c = { V: 0, G: 1, A: 2, R: 3 }[t[0]];
  if (c === undefined) return null;
  if (t.length > 1 && !/^(VERD|GIALL|ARANC|ROSS)/.test(t)) return null; // per esempio "BIANCO" non conta
  return c;
}

/** Data italiana YYYY-MM-DD di un istante. */
export function dataRoma(ms) {
  return new Intl.DateTimeFormat('sv-SE', { timeZone: 'Europe/Rome' }).format(new Date(ms));
}

/**
 * Riassume il file di allerta di un'area (Piem-G a periodi giornalieri, Lig-D ora per ora)
 * in un elenco di giorni, da oggi in avanti: colore massimo, colore per rischio e, se oltre il verde, le ore.
 */
export function riassumiAllerta(file, oggi) {
  const giorni = new Map();
  for (const p of file?.ALLERTE || []) {
    const [data, oraI] = String(p.DATA_I || '').split(' ');
    if (!data || data < oggi) continue;
    const [dataF, oraFine] = String(p.DATA_F || '').split(' ');
    const oraF = dataF && dataF > data ? '24' : oraFine; // "2026-12-03 00" chiude il giorno 2 alle 24
    const g = giorni.get(data) || { data, max: 0, rischi: {}, dalle: null, alle: null };
    let maxPeriodo = 0;
    for (const k of Object.keys(RISCHI_ALLERTA)) {
      const c = codiceColore(p[k]);
      if (c == null) continue;
      g.rischi[k] = Math.max(g.rischi[k] ?? 0, c);
      maxPeriodo = Math.max(maxPeriodo, c);
    }
    maxPeriodo = Math.max(maxPeriodo, codiceColore(p.MAX) ?? 0);
    if (maxPeriodo > 0) {
      if (g.dalle == null || oraI < g.dalle) g.dalle = oraI;
      if (g.alle == null || oraF > g.alle) g.alle = oraF;
    }
    g.max = Math.max(g.max, maxPeriodo);
    giorni.set(data, g);
  }
  const elenco = [...giorni.values()].sort((a, b) => a.data.localeCompare(b.data));
  return {
    area: file?.AREA || '', emissione: String(file?.DATA_E || ''), giorni: elenco,
    max: elenco.reduce((m, g) => Math.max(m, g.max), 0),
  };
}

function chiaveGiorno(g) {
  return [g.max, Object.keys(g.rischi || {}).sort().map((k) => k + g.rischi[k]).join(','), g.max ? `${g.dalle}-${g.alle}` : ''].join('|');
}

/**
 * 'nuova' se per un giorno ancora valido c'è un colore oltre il verde nuovo o diverso (colore, rischi od orari),
 * 'fine' se ora è tutto verde e prima no, altrimenti null.
 * Il confronto è giorno per giorno: quando a mezzanotte un giorno esce dal bollettino non riparte l'avviso.
 */
export function decidiAvvisoAllerta(prec, r) {
  const vecchi = new Map((prec?.giorni || []).map((g) => [g.data, chiaveGiorno(g)]));
  if (r.giorni.some((g) => g.max > 0 && vecchi.get(g.data) !== chiaveGiorno(g))) return 'nuova';
  if (r.max === 0 && (prec?.max ?? 0) > 0) return 'fine';
  return null;
}

function etichettaGiorno(data, oggi) {
  const domani = dataRoma(Date.parse(`${oggi}T12:00:00Z`) + 86400000);
  const [, m, d] = data.split('-');
  return data === oggi ? `Oggi ${d}/${m}` : data === domani ? `Domani ${d}/${m}` : `${d}/${m}`;
}

function formatEmissione(e) {
  const m = /^(\d{4})-(\d{2})-(\d{2})[ T](\d{2}):(\d{2})/.exec(e);
  return m ? `${m[3]}/${m[2]} alle ${m[4]}:${m[5]}` : '';
}

/** Titolo e testo della comunicazione automatica. */
export function testoAllerta(azione, r, zona, oggi) {
  const em = formatEmissione(r.emissione);
  const fonte = `Fonte: ${zona.ente}${em ? `, bollettino emesso il ${em}` : ''}.`;
  if (azione === 'fine') {
    return { title: `Fine allerta: ${zona.nome}`, body: `Allerta terminata: il bollettino in vigore riporta VERDE (nessuna allerta) per ${zona.nome}.\n${fonte}` };
  }
  const righe = r.giorni.map((g) => {
    let t = `${etichettaGiorno(g.data, oggi)}: ${NOMI_COLORE[g.max]}`;
    if (g.max > 0) {
      const ore = g.dalle && g.alle && !(g.dalle === '00' && ['24', '00'].includes(g.alle)) && !(g.dalle === '12' && g.alle === '24' && g.data === oggi)
        ? ` dalle ${g.dalle} alle ${g.alle}` : '';
      const quali = Object.entries(g.rischi).filter(([, c]) => c > 0).sort((a, b) => b[1] - a[1])
        .map(([k, c]) => `${RISCHI_ALLERTA[k]} ${NOMI_COLORE[c].toLowerCase()}`);
      t += `${ore}${quali.length ? ` (${quali.join(', ')})` : ''}`;
    }
    return t;
  });
  return {
    title: `Allerta ${NOMI_COLORE[r.max]}: ${zona.nome}`,
    body: `${righe.join('\n')}\n${fonte}\nSegui le indicazioni del piano comunale di protezione civile.`,
  };
}
