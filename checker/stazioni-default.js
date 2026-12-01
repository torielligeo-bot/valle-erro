// Stazioni di partenza per l'app Valle Erro.
// Dati anagrafici presi dal file misureAnagrafica.json di Meteo 3R (ARPA Piemonte),
// che contiene anche le stazioni ARPAL della Liguria (rete LIG).
//
// IDROMETRI: soglie in metri sullo zero idrometrico.
//   Cartosio Erro usa le soglie ufficiali ARPA (pre-allerta, guardia, pericolo).
// PLUVIOMETRI: soglie in mm su 1, 3 e 24 ore. Sono valori PROVVISORI,
//   da tarare con gli eventi storici prima di fidarsi degli allarmi.

const PIOGGIA_PROVVISORIA = { P_1H: [20, 35, 50], P_3H: [40, 70, 100], P_24H: [80, 130, 180] };

export const STAZIONI_DEFAULT = [
  // Idrometri
  { id: 'PIE_284', nome: 'Cartosio Erro', comune: 'Cartosio', tipo: 'I', lat: 44.57333, lon: 8.42111,
    soglie: [1.6, 2.4, 3.2], crescita: 30, enabled: true, ordine: 1,
    note: 'Soglie ufficiali ARPA Piemonte: pre-allerta 1,6 m, guardia 2,4 m, pericolo 3,2 m.' },
  { id: 'PIE_236', nome: 'Mombaldone Bormida', comune: 'Mombaldone', tipo: 'I', lat: 44.56889, lon: 8.335,
    soglie: [4.5, 5.6, 6.4], crescita: 40, enabled: false, ordine: 20,
    note: 'Bormida di Spigno, a monte di Acqui. Soglie ufficiali ARPA. Disattivata: fuori dal bacino dell\'Erro.' },
  { id: 'PIE_387', nome: 'Cessole Bormida', comune: 'Cessole', tipo: 'I', lat: 44.64924, lon: 8.24906,
    soglie: [2.5, 3.3, 4.0], crescita: 40, enabled: false, ordine: 21,
    note: 'Bormida di Millesimo. Soglie ufficiali ARPA. Disattivata: fuori dal bacino dell\'Erro.' },

  // Pluviometri nel bacino dell'Erro o sullo spartiacque
  { id: 'LIG_SASSL', nome: 'Sassello', comune: 'Sassello (SV)', tipo: 'P', lat: 44.48233, lon: 8.48572,
    pioggia: PIOGGIA_PROVVISORIA, enabled: true, ordine: 2, note: 'ARPAL, alta valle Erro.' },
  { id: 'LIG_MNINF', nome: 'Montenotte Inferiore', comune: 'Cairo Montenotte (SV)', tipo: 'P', lat: 44.41259, lon: 8.41176,
    pioggia: PIOGGIA_PROVVISORIA, enabled: true, ordine: 3, note: 'ARPAL, testata dell\'Erro.' },
  { id: 'PIE_231', nome: 'Pareto', comune: 'Pareto', tipo: 'P', lat: 44.52722, lon: 8.38917,
    pioggia: PIOGGIA_PROVVISORIA, enabled: true, ordine: 4, note: 'ARPA Piemonte.' },
  { id: 'PIE_127', nome: 'Ponzone Bric Berton', comune: 'Ponzone', tipo: 'P', lat: 44.51833, lon: 8.53917,
    pioggia: PIOGGIA_PROVVISORIA, enabled: true, ordine: 5, note: 'ARPA Piemonte, spartiacque Erro-Orba.' },
  { id: 'PIE_243', nome: 'Ponzone Cimaferle', comune: 'Ponzone', tipo: 'P', lat: 44.55361, lon: 8.49222,
    pioggia: PIOGGIA_PROVVISORIA, enabled: true, ordine: 6, note: 'ARPA Piemonte.' },
  { id: 'LIG_DEGIR', nome: 'Dego - Girini', comune: 'Dego (SV)', tipo: 'P', lat: 44.45176, lon: 8.33939,
    pioggia: PIOGGIA_PROVVISORIA, enabled: true, ordine: 7, note: 'ARPAL, spartiacque Erro-Bormida.' },
  { id: 'LIG_CCADB', nome: 'Colle di Cadibona', comune: 'Savona', tipo: 'P', lat: 44.33297, lon: 8.38289,
    pioggia: PIOGGIA_PROVVISORIA, enabled: false, ordine: 8, note: 'ARPAL, crinale appenninico. Fuori bacino, utile come anticipo.' },
  { id: 'LIG_PIAMP', nome: 'Piampaludo', comune: 'Sassello (SV)', tipo: 'P', lat: 44.4623, lon: 8.58092,
    pioggia: PIOGGIA_PROVVISORIA, enabled: false, ordine: 9, note: 'ARPAL, bacino dell\'Orba, vicino allo spartiacque.' },
  { id: 'PIE_101', nome: 'Acqui Terme', comune: 'Acqui Terme', tipo: 'P', lat: 44.67861, lon: 8.47972,
    pioggia: PIOGGIA_PROVVISORIA, enabled: true, ordine: 10, note: 'ARPA Piemonte, chiusura della valle.' },

  // Rete Dati Meteo Asti (stazioni amatoriali, dati ogni pochi minuti).
  // dmaId è il codice della stazione nell'endpoint maps.datimeteoasti.it/api/mapStations.
  { id: 'DMA_giusvalla', dmaId: 'giusvalla', fonte: 'DMA', nome: 'Giusvalla', comune: 'Giusvalla (SV)', tipo: 'P',
    lat: 44.4495, lon: 8.3934, pioggia: PIOGGIA_PROVVISORIA, enabled: true, ordine: 11,
    note: 'Dati Meteo Asti (rete LIMET), alta valle Erro, 475 m.' },
  { id: 'DMA_cimaferle', dmaId: '80:F1:B2:E8:07:5C', fonte: 'DMA', nome: 'Ponzone Cimaferle (DMA)', comune: 'Ponzone', tipo: 'P',
    lat: 44.55011, lon: 8.492746, pioggia: PIOGGIA_PROVVISORIA, enabled: true, ordine: 12,
    note: 'Dati Meteo Asti, 685 m. Vicina al pluviometro ARPA di Cimaferle: utile come confronto.' },
  { id: 'DMA_sassello_alberola', dmaId: 'sassello-alberola', fonte: 'DMA', nome: 'Sassello Alberola', comune: 'Sassello (SV)', tipo: 'P',
    lat: 44.459722, lon: 8.554444, pioggia: PIOGGIA_PROVVISORIA, enabled: true, ordine: 13,
    note: 'Dati Meteo Asti (rete LIMET), 1000 m, spartiacque Erro-Orba.' },
  { id: 'DMA_monte_beigua', dmaId: 'monte-beigua', fonte: 'DMA', nome: 'Monte Beigua', comune: 'Varazze (SV)', tipo: 'P',
    lat: 44.4327, lon: 8.5637, pioggia: PIOGGIA_PROVVISORIA, enabled: true, ordine: 14,
    note: 'Dati Meteo Asti (rete LIMET), 1285 m, crinale appenninico: anticipa la pioggia in arrivo.' },
  { id: 'DMA_acqui_fontana', dmaId: 'acqui-terme', fonte: 'DMA', nome: "Acqui Terme Fontana d'Orto", comune: 'Acqui Terme', tipo: 'P',
    lat: 44.681, lon: 8.458, pioggia: PIOGGIA_PROVVISORIA, enabled: true, ordine: 15,
    note: 'Dati Meteo Asti, chiusura della valle.' },
  { id: 'DMA_acqui_cml', dmaId: '29:dd:15:de:9a:5c', fonte: 'DMA', nome: 'Acqui Terme (CML)', comune: 'Acqui Terme', tipo: 'P',
    lat: 44.6767, lon: 8.4607, pioggia: PIOGGIA_PROVVISORIA, enabled: false, ordine: 16,
    note: 'Dati Meteo Asti (rete CML). Doppione di Acqui, spenta.' },
  { id: 'DMA_grognardo', dmaId: 'C4:93:00:1E:51:FF', fonte: 'DMA', nome: 'Grognardo Poggio', comune: 'Grognardo', tipo: 'P',
    lat: 44.630265, lon: 8.484241, pioggia: PIOGGIA_PROVVISORIA, enabled: false, ordine: 17,
    note: 'Dati Meteo Asti. Valle del Visone, appena fuori dal bacino dell\'Erro: spenta.' },
];

export function rete(id) { return id.split('_')[0]; }
export function fonte(s) { return s.fonte || (s.id.startsWith('DMA_') ? 'DMA' : 'M3R'); }
