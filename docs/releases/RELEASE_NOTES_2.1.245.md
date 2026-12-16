## Safeer Browser TV 2.1.245 · Safeer OS 0.5.123 · Safeer Player 0.2.89

### Torrenti
- Na televizorju se torrenti nalagajo samo, ko je priključen prenosni disk ali dovolj velik USB (ali disk, ki ga je televizor vzel za razširjen pomnilnik). Brez diska prenos ne začne in prikaže jasno sporočilo. Predvajanje drugih vsebin ni prizadeto. Na telefonu in tablici se nič ne spremeni.
- Če je bil torrent na televizorju naložen v notranji pomnilnik, še preden je bil disk priključen, se te datoteke ne čistijo, dokler je disk priključen. Odstraniš jih lahko po odklopu diska.

### Safeer Link
- Krog zaupanja: naprava, ki je bila odstranjena iz kroga, se po ponovnem zagonu ne vrne več zaradi zaokroževanja časa odstranitve, ki ga je poslal starejši sosed.
- Krog zaupanja: ime naprave z oddaljenim časom imenovanja več kot en dan v prihodnosti ne zaklene imena.
- Sporočila med središči prek mesh imajo podpis izvornega središča. Središče, ki sporočilo posreduje, ga ne more več predstaviti kot sporočilo naprave, ki je pri drugem središču, ne da bi to središče sporočilo podpisalo. Podpis naprave sama (zaščita pred središčem, ki laže o napravi pri sosedu) še ni vključen in je načrtovan pozneje.
- Neposreden promet med napravami in središčem deluje kot doslej, tudi s starejšimi različicami. Posredovanje prek vmesnega središča (en skok) deluje samo, kadar imajo novo različico vsa središča na poti; do takrat se tak promet zavrne. Če se ura središča razlikuje za več kot 5 minut, njegov podpis ne velja (neposreden promet teče naprej).

### Zaslon računalnika na TV
- Sprejemnik zaslona pravilno šteje slike v dekoderju. Prej je štel tudi pomožne enote toka, zato je nov ključni okvir zahteval že po vsaki sekundi brez slike, tudi ko računalnik ni nič poslal.
