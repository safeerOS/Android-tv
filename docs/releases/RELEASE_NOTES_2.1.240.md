## Safeer Browser TV 2.1.240 · Safeer OS 0.5.118 · Safeer Player 0.2.86

### Safeer Link
- 6-mestna koda naprave zdaj preveri, da središče res pozna kodo (SPAKE2). Tudi pri kodi QR mora središče dokazati, da pozna skrivnost.
- Ob menjavi središča ostane član kroga povezan brez nove kode, tuj oglas pa ne odstrani zaupane povezave.
- Za novo 6-mestno kodo in QR potrebujejo vse naprave novo različico.
- Popravljeno: naprava, ki je po starejši menjavi središča ostala brez shranjenega potrdila, ga znova dobi od središča iz svojega kroga.

### Varnost
- Namestitev aplikacije iz datoteke ali prenosa pokaže podpisnika in zavrne APK z drugim podpisnikom, kot ga ima že nameščena aplikacija, ter lažno Safeerjevo aplikacijo.
- Spletni odjemalec ob novi pridružitvi dobi kratkoživ žeton; odvzem dostopa takoj ukine tokove in datoteke; umaknjeni napravi se povezava zapre.
- Strožje preverjanje naslovov v domačem omrežju pri pretakanju in dodatkih ter odgovorov zvočnikov.
- Dnevniki brskalnika ne vsebujejo več celih naslovov.
