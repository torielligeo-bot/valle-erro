# App Valle Erro: come metterla in funzione

L'app avvisa chi la installa quando un idrometro o un pluviometro della valle dell'Erro supera una soglia. Il telefono suona come una sveglia, anche in silenzioso, e si apre una schermata gialla, arancione o rossa che resta lì finché non si preme "Ricevuto". Dal pannello di gestione vedi chi ha confermato e chi no.

Il sistema ha tre pezzi:

1. Il servizio di controllo (cartella `checker`). Ogni 5 minuti legge le stazioni, le confronta con le soglie e manda le notifiche. Gira gratis su GitHub Actions.
2. Firebase. Tiene utenti, stazioni, soglie e storico degli allarmi, e consegna le notifiche ai telefoni. Il piano gratuito basta.
3. L'app Android (cartella `android`). GitHub la compila e pubblica l'APK da scaricare.

La cartella `PRIVATO` contiene la chiave di firma dell'app e le sue password. Non va caricata su GitHub (il file `.gitignore` la esclude già) e va conservata anche su una chiavetta.

## Da dove arrivano i dati

Le stazioni ufficiali si leggono dai file pubblici di Meteo 3R, l'app di ARPA Piemonte. Gli stessi file contengono anche le stazioni ARPAL della Liguria, quindi Sassello e Montenotte arrivano dalla stessa fonte. I dati escono ogni 30 minuti, con 30-60 minuti di ritardo sulla misura.

Stazioni caricate al primo avvio:

- Idrometro Cartosio Erro, con le soglie ufficiali ARPA: 1,6 m (attenzione), 2,4 m (preallarme), 3,2 m (allarme). In più scatta "attenzione" se il livello sale di 30 cm in un'ora.
- Pluviometri attivi: Sassello e Montenotte Inferiore (ARPAL), Pareto, Ponzone Bric Berton, Ponzone Cimaferle, Acqui Terme (ARPA), Dego Girini (ARPAL).
- Caricati ma spenti, da accendere se servono: Colle di Cadibona, Piampaludo, gli idrometri di Mombaldone e Cessole sulla Bormida.

Le soglie dei pluviometri sono provvisorie (1 ora: 20/35/50 mm, 3 ore: 40/70/100 mm, 24 ore: 80/130/180 mm). Vanno tarate sugli eventi passati prima di fidarsi degli allarmi di pioggia. Si cambiano dall'app: Gestione > Stazioni e soglie.

In più ci sono le stazioni amatoriali della rete Dati Meteo Asti, lette dalla stessa fonte della loro mappa (maps.datimeteoasti.it). Sono aggiornate ogni pochi minuti, molto più in fretta di ARPA:

- Attive: Giusvalla, Ponzone Cimaferle, Sassello Alberola, Monte Beigua, Acqui Terme Fontana d'Orto.
- Caricate ma spente: Acqui Terme (rete CML), Grognardo Poggio (valle del Visone).

Queste stazioni danno solo la pioggia caduta dall'inizio della giornata. Il servizio salva una lettura ogni 5 minuti e da lì calcola la pioggia di 1, 3 e 24 ore: la cumulata di 3 ore è disponibile dopo 3 ore di funzionamento, quella di 24 ore dopo un giorno. Sono stazioni private, quindi un dato strano va sempre confrontato con quelle ARPA vicine. Il servizio scarica il loro file (circa 1 MB) ogni 5 minuti: conviene avvisare l'associazione Dati Meteo Asti e chiedere se per loro va bene.

## Passo 1: Firebase

1. Vai su console.firebase.google.com e crea un progetto, per esempio "valle-erro". Google Analytics non serve.
2. Aggiungi un'app Android con nome pacchetto `it.avopc.valleerro`. Scarica il file `google-services.json` e tienilo da parte.
3. Authentication > Inizia > Email/password > Abilita.
4. Firestore Database > Crea database, posizione `eur3` o `europe-west`, modalità produzione.
5. Firestore > Regole: cancella tutto, incolla il contenuto di `firebase/firestore.rules` e pubblica.
6. Impostazioni progetto (rotella) > Account di servizio > Genera nuova chiave privata. Si scarica un file JSON: è la chiave che usa il servizio di controllo. Trattalo come una password.

L'amministratore principale è `torielli.geo@gmail.com`. Se vuoi usare un'altra email, cambiala in tre punti: `firebase/firestore.rules`, `android/app/src/main/java/it/avopc/valleerro/Dati.kt` (riga SUPER_ADMIN) e la variabile `SUPER_ADMIN_EMAIL` su GitHub.

## Passo 2: GitHub

1. Con l'account torielligeo-bot crea un repository nuovo, per esempio `valle-erro`, pubblico. Deve essere pubblico perché i repository privati hanno 2.000 minuti gratis al mese e il controllo ogni 5 minuti ne usa molti di più. Nel codice non ci sono password: stanno tutte nei "secrets", che restano privati.
2. Carica il contenuto di questa cartella (con GitHub Desktop o trascinando i file sul sito). La cartella `PRIVATO` resta fuori.
3. Settings > Actions > General > Workflow permissions: scegli "Read and write permissions" e salva.
4. Settings > Secrets and variables > Actions > New repository secret. Crea questi:

   - `FIREBASE_SERVICE_ACCOUNT`: tutto il contenuto del file JSON dell'account di servizio (passo 1.6)
   - `GOOGLE_SERVICES_JSON`: tutto il contenuto di `google-services.json` (passo 1.2)
   - `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_PASSWORD`, `KEY_ALIAS`: i valori sono in `PRIVATO/LEGGIMI-chiave-firma.txt`

   Per il backup settimanale via email (facoltativo):

   - `SMTP_USER`: un indirizzo Gmail che spedisce, per esempio quello dell'associazione
   - `SMTP_PASS`: una "password per le app" di quel Gmail (Account Google > Sicurezza > Verifica in due passaggi > Password per le app). Non la password normale.

   Nella scheda Variables puoi mettere `BACKUP_TO` con l'indirizzo che riceve il backup. Se non c'è, arriva all'amministratore principale.

## Passo 3: prima accensione

Dalla scheda Actions del repository:

1. "Controllo stazioni" > Run workflow. Al primo giro carica le stazioni su Firebase. Da lì in poi parte da solo ogni 5 minuti.
2. "Ricava il perimetro del bacino" > Run workflow. Calcola il bacino dell'Erro dal modello del terreno Copernicus, controlla che Cartosio e Sassello siano dentro e Mombaldone fuori, lo salva nell'app e lancia la compilazione. Se il controllo non torna, il workflow si ferma e lo dice: in quel caso si sposta il punto di chiusura (di default l'Erro all'altezza di Melazzo).
3. "Compila APK" parte da solo dopo il punto 2. Alla fine l'APK si trova nella pagina Releases del repository, con un link fisso da mandare agli utenti.

## Passo 4: il tuo telefono

1. Installa l'APK, apri l'app, "Sono nuovo: registrati" con la tua email. Entri già come amministratore.
2. Impostazioni: concedi tutti i permessi della scheda "Perché l'allarme suoni davvero" e premi "Prova l'allarme su questo telefono".
3. Manda il link dell'APK alle persone dei Comuni. Quando si registrano ti arriva una notifica e le approvi da Gestione > Utenti.
4. Quando sono dentro tutti, Gestione > "Invia una prova di allarme a tutti" e poi controlla nello storico chi ha confermato.

## Cose da sapere

- Il controllo di GitHub può partire con qualche minuto di ritardo nelle ore di traffico. Sommato al ritardo dei dati ARPA, tra la misura e l'allarme possono passare 45-75 minuti. Per questo contano molto i pluviometri a monte.
- Se il servizio si ferma, in alto nell'app compare "il controllo non risponde" e GitHub ti manda un'email per ogni esecuzione fallita.
- GitHub spegne i controlli programmati dopo 60 giorni senza modifiche al repository. Il workflow "Mantieni attivo" fa un piccolo aggiornamento il primo di ogni mese, così non succede.
- Chi è senza campo riceve l'allarme quando il telefono torna in rete (anche col solo Wi-Fi), fino a 6 ore dopo.
- I dati stanno su Firebase. Se perdi il telefono installi l'app su un altro e rientri con la tua email. Il backup per email arriva ogni settimana; da Gestione > Backup ne fai uno quando vuoi e lo salvi dove preferisci, anche su Google Drive.
- Per far partire il controllo da un server diverso da GitHub (più puntuale) la strada è una Cloud Function di Firebase. Richiede il piano a consumo con carta, ma con questi volumi resta a costo zero. Si può fare in un secondo momento.

## Avvertenza

L'app è un monitoraggio integrativo per l'informazione locale. Non sostituisce i bollettini di allerta di ARPA Piemonte e ARPAL né le procedure dei piani comunali di protezione civile.

Dati: ARPA Piemonte (CC BY 4.0) e ARPAL Liguria tramite Meteo 3R; rete amatoriale Dati Meteo Asti.
