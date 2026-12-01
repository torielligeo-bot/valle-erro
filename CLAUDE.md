# Progetto Valle Erro: istruzioni per Claude Code

Questa cartella contiene l'app Android "Valle Erro" (allerta idrometri e pluviometri della valle del torrente Erro, AVOPC Acqui Terme), il servizio di controllo in `checker/` e i workflow GitHub in `.github/workflows/`. La guida completa per le persone è `LEGGIMI.md`.

Lorenzo ti chiede di completare la messa in funzione. Rispondi in italiano.

## Già fatto (1 dicembre 2026)

- Progetto Firebase `valle-erro` creato (numero progetto 34325894646), piano Spark.
- Authentication: Email/password abilitato.
- Firestore: database `(default)` in `eur3`, modalità produzione, regole di `firebase/firestore.rules` già pubblicate.
- App Android registrata: pacchetto `it.avopc.valleerro`, ID app `1:34325894646:android:cd4d6a39660426dfe7a3d7`.
- Chiave di firma dell'app in `PRIVATO/` (password in `PRIVATO/LEGGIMI-chiave-firma.txt`).
- Amministratore principale: torielli.geo@gmail.com.

## Da fare

1. **google-services.json.** Già fatto: è in `PRIVATO/google-services.json` (progetto valle-erro, pacchetto it.avopc.valleerro). Non va copiato in `android/app/`: lo scrive il workflow a partire dal secret.

2. **Chiave dell'account di servizio Firebase.** Già fatto: è in `PRIVATO/service-account.json` (originale in `..\chiavi\`). Non stamparne mai il contenuto.

3. **Repository GitHub.** Con l'account `torielligeo-bot` (verifica con `gh auth status`) crea il repository pubblico `torielligeo-bot/valle-erro`. Deve essere pubblico perché il controllo ogni 5 minuti supera i minuti gratuiti dei repository privati; nel codice non ci sono password.
   ```
   git init -b main
   git add .            # .gitignore esclude PRIVATO/, *.jks, google-services.json
   git status           # controlla che PRIVATO/ e ValleErro.zip NON ci siano
   git commit -m "App Valle Erro: servizio di controllo e app Android"
   gh repo create torielligeo-bot/valle-erro --public --source . --push
   ```
   Se `ValleErro.zip` compare tra i file da aggiungere, toglilo prima del commit: contiene la cartella PRIVATO.

4. **Permessi dei workflow.** `gh api -X PUT repos/torielligeo-bot/valle-erro/actions/permissions/workflow -f default_workflow_permissions=write`

5. **Secrets e variabili** (leggi i valori dai file, non scriverli a mano):
   ```
   gh secret set FIREBASE_SERVICE_ACCOUNT < PRIVATO/service-account.json
   gh secret set GOOGLE_SERVICES_JSON < PRIVATO/google-services.json
   gh secret set KEYSTORE_BASE64 < PRIVATO/valleerro.jks.base64.txt
   gh secret set KEY_ALIAS --body valleerro
   ```
   `KEYSTORE_PASSWORD` e `KEY_PASSWORD` hanno lo stesso valore, scritto in `PRIVATO/LEGGIMI-chiave-firma.txt`: estrailo con uno script e passalo a `gh secret set` senza mostrarlo a video.
   `gh variable set SUPER_ADMIN_EMAIL --body torielli.geo@gmail.com`
   Per il backup via email servono `SMTP_USER` e `SMTP_PASS` (password per le app di Gmail): chiedi a Lorenzo se vuole attivarlo ora.

6. **Prima accensione** (dopo ogni comando segui l'esecuzione con `gh run watch`):
   - `gh workflow run controllo.yml`: al primo giro carica le stazioni su Firestore. Controlla nel log che le stazioni siano lette senza errori, sia Meteo 3R sia Dati Meteo Asti.
   - `gh workflow run bacino.yml`: calcola il perimetro del bacino dal DEM Copernicus, lo salva in `android/app/src/main/assets/bacino_erro.geojson` e lancia la compilazione dell'APK. Se i controlli di plausibilità falliscono, riprova spostando il punto di chiusura (`-f lat=... -f lon=...`) lungo l'Erro tra Melazzo e la confluenza in Bormida.
   - `compila-apk.yml` parte da solo dopo il bacino. Il codice Kotlin non è mai stato compilato prima: se la build fallisce, leggi l'errore con `gh run view --log-failed`, correggi il sorgente, fai commit e push, e ripeti finché l'APK non viene pubblicato nelle Releases.

7. **Verifica finale.** Il workflow "Controllo stazioni" deve girare da solo ogni 5 minuti. Il documento `status/checker` su Firestore si aggiorna a ogni giro. Dai a Lorenzo il link della release con l'APK.

## Regole

- Non caricare mai su GitHub la cartella `PRIVATO/`, le chiavi o `ValleErro.zip`.
- Non stampare a video password, chiavi private o il contenuto del service account.
- Le prove della logica del servizio sono in `checker/test.js` (`cd checker && npm ci && node test.js`): falle girare dopo ogni modifica al servizio.
