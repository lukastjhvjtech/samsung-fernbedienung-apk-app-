# TV-Fernbedienung (Android-APK für Galaxy S20 FE 5G)

Gefertigte APK: **`TV-Fernbedienung.apk`** (release-signiert, ~4,5 MB)
Paketname: `de.example.tvremote` · minSdk 24 (Android 7+) · targetSdk 34

## ⚠️ Wichtiger Hinweis zum S20 FE 5G
Das **Galaxy S20 FE hat keinen Infrarot-Sender** – eine reine "IR-Fernbedienung"-App
kann damit also nicht funktionieren. Diese App steuert den Fernseher daher über das
**Heimnetzwerk (WLAN/LAN)** per UPnP/DLNA – genau wie die offizielle *Samsung SmartThings*
App. Damit lassen sich praktisch alle modernen TVs (Samsung, LG, Sony, Philips …) steuern,
sofern Handy und TV im **selben WLAN** sind. Ein IR-Reiter ist trotzdem enthalten und
aktiviert sich automatisch auf Geräten mit IR-Blaster.

## Installation
1. `TV-Fernbedienung.apk` aufs Handy kopieren (USB, Download o. ä.)
2. Auf dem Handy: Einstellungen → Apps → "Installation unbekannter Quellen" erlauben
   bzw. beim Öffnen der APK bestätigen
3. App starten → Berechtigung „Geräte in der Nähe“ erlauben

## Benutzung
1. **TV suchen** drücken – die App sendet ein SSDP-Multicast (239.255.255.250:1900)
   und listet gefundene UPnP-MediaRenderer (TVs) im Dropdown auf
2. TV auswählen, dann Tasten benutzen:
   - ⏻ Power, 🔇 Mute, INPUT (Quelle), GUIDE
   - VOL +/− (UPnP SetVolume), CH ▲/▼
   - Navigationskreuz (▲▼◀▶ OK), BACK, HOME
   - Ziffernblock 0–9
3. Am TV muss die Netzwerksteuerung aktiv sein:
   - Samsung: Einstellungen → Allgemein → Externe Geräte → **Einfache Einrichtung / DLNA** aktivieren
   - Allgemeiner: „Fernbedienung per App“, „Anzeige auf anderen Geräten“ o. ä. einschalten

## Technische Umsetzung
| Komponente | Datei | Beschreibung |
|---|---|---|
| UI (Tabs, Tastenfeld) | `MainActivity.java`, `res/layout/activity_main.xml` | TabHost: WLAN- & IR-Reiter |
| WLAN-Steuerung | `TvController.java` | SSDP-Scan, Device-Description-Parsing, SOAP (RemoteControl:SendKey, RenderingControl:SetVolume, AVTransport:SetPower) |
| IR-Steuerung | `IrSender.java` | ConsumerIrManager, 38-kHz-NEC-32bit-Codes für Samsung-TVs |

## Eigenen Build durchführen
```bash
cd TV-Remote
./gradlew assembleRelease        # -> app/build/outputs/apk/release/app-release.apk
```
Build-Umgebung: Android SDK 34, Build-Tools 34.0.0, Gradle 8.7, AGP 8.5.2, JDK 17.
Der Release-Build ist mit `tvremote.jks` signiert (Passwort: `tvremote`) – für
Produktivnutzung eigenen Keystore verwenden.

## Grenzen / Hinweise
- Ältere TVs ohne UPnP MediaRenderer oder reine Bluetooth-Fernbedienungen werden nicht unterstützt
- Manche Samsung-TVs (neuere Tizen-Modelle) verlangen für volle Steuerung das Pairing-Verfahren
  von SmartThings; Grundfunktionen (Power/Lautstärke/Tastendruck via RC:SendKey)
  funktionieren meist auch ohne
- Die App setzt keine App-Restarts voraus: Nach dem Netzwerkwechsel einfach erneut „TV suchen“ drücken
