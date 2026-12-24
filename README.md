# Zprávy+

Lehká aplikace pro Android s widgetem, který nahrazuje Google Discover. Ikonou aplikace nebo tlačítkem ve widgetu jdou
stejné zprávy otevřít přes celý displej. V telefonu se jmenuje Zprávy+, v kódu Google News Plus (`cz.googlenewsplus`). Výběr a pořadí zpráv bere z Google Zpráv (české vydání), obrázek a začátek článku si telefon stáhne
přímo od vydavatele. Google je v Česku od prosince 2022 u vydavatelů z EU neukazuje.

Jen pro osobní použití: podmínky RSS Google Zpráv jiné nedovolují, APK proto nikde nezveřejňovat.

## Sestavení

    pwsh -File C:\git\zpravy\sestav.ps1          # výsledek C:\git\zpravy\build\google-news-plus.apk
    pwsh -File C:\git\zpravy\sestav.ps1 -Test    # předtím spustí testy jádra
    pwsh -File C:\git\zpravy\sestav.ps1 -Zive    # testy a měření na 40 skutečných článcích (asi minutu)

Potřebuje JDK 21 a Android SDK (build-tools 36.1.0, platforma 36), cesty jsou na začátku skriptu. Měření pouštět nejvýš
jednou za čas, Google po větším počtu dotazů z jedné adresy odpovídá chybou 429.

Podpisový klíč vznikne při prvním sestavení ve složce `C:\git\zpravy\klic`. Není v gitu a je potřeba ho zálohovat. Bez
něj nejde nainstalovanou aplikaci aktualizovat, jen odinstalovat a nainstalovat znovu. Při vydání nové verze zvýšit
`$verze` v `sestav.ps1`.

## Instalace na Galaxy S23 Ultra

1. Nastavení > Zabezpečení a soukromí > Automatický blokátor: dočasně vypnout.
2. Přenést APK do telefonu a otevřít ho v aplikaci Moje soubory (nebo `adb install -r build\google-news-plus.apk`). Pak
   blokátor zase zapnout.
3. Podržet prst na ploše, přidat novou prázdnou stránku, na ni widget Zprávy+ a roztáhnout ho přes celou stránku.
4. V úpravách plochy přejet na stránku úplně vlevo a vypnout Discover. Stránku s widgetem přetáhnout na první místo a na
   původní hlavní stránce klepnout na ikonu domečku.
5. Víc místa pro widget: podržet prst na prázdném místě plochy > Nastavení > Zobrazit vyhledávání na domovské obrazovce,
   vypnout Vyhledávání (lišta Google) a widget roztáhnout dolů. Spodní řadu ikon umí skrýt jen Good Lock > Home Up.
6. Nastavení > Baterie > Limity používání na pozadí > Aplikace, které se nikdy neuspí: přidat Zprávy+. Jinak může
   One UI automatickou obnovu časem zastavit.

Kdo má ještě starou aplikaci Moje zprávy (`cz.mojezpravy`, verze 1 a 2): Zprávy+ se nainstalují vedle ní jako nová
aplikace. Opsat nastavení, vyměnit widget a starou odinstalovat.

Dvojí stisk bočního tlačítka: Nastavení > Pokročilé funkce > Boční tlačítko > Dvojí stisknutí > Zprávy+.

## Co umí

- „Píší i: …“ na kartě ukáže titulky jiných vydavatelů o téže události. Google je posílá rovnou v seznamu zpráv,
  ale ne u všech rubrik (u Technologií a u témat chybí).
- Přečtené karty zešednou, pamatují se 7 dní. Zešednou i ty, které na celé obrazovce při listování odjedou nahoru z displeje
  (jde vypnout). Stejná zpráva se pozná podle titulku, takže zešedne ve všech záložkách i ve widgetu, jen v Uložených
  zůstane. Prolistované zprávy čtení nahlas nepřeskakuje a do řazení podle čtení se nepočítají. Listování ve widgetu
  Android nehlásí.
- Nabídka ⋮ na kartě: uložit na později, přečíst nahlas, sdílet, skrýt zdroj. Skrývá se jen v telefonu, vrátit zdroj jde v nastavení.
- Záložky na celé obrazovce, dole pod zprávami: Vše, vybrané rubriky, témata, Moje weby a Uložené. Mají ikonu a krátký
  popisek, podržením se ukáže celý název. Do šířky telefonu se jich vejde 9, s více se pás posouvá a na kraji
  je šipka.
- Moje témata (`Tema.java`): jak široce hledat, určí číslo v závorce za tématem, třeba `Písek (3)`:
  - `(1)` celé téma v titulku přesně tak, jak je napsané, bez skloňování,
  - `(2)` v titulku i skloňované, platí i bez závorky. U víceslovných témat stačí v titulku poslední slovo, ostatní mohou
    být v článku,
  - `(3)` kdekoli v článku,
  - `(4)` volně, i podobná slova a příbuzné zprávy.

  U `(1)` a `(2)` se Písek a písek rozliší podle velkého písmena v titulcích. Téma s operátory Googlu (uvozovky, OR,
  dvojtečka, minus) se nekontroluje.
- Moje weby: v nastavení jde přidat libovolné RSS (jen formát RSS, Atom ne). Rozbalovací nabídka nad záložkami
  ukáže všechny weby dohromady, jednu kategorii, nebo jeden web od nejnovějších článků. Ve widgetu a v záložce Vše jsou,
  jen když se to v nastavení zapne, nebo když nic jiného vybrané není.
- Kategorie webů se píšou v nastavení mezi adresy: řádek bez tečky je název kategorie pro adresy pod ním, adresy nad první
  kategorií zůstanou nezařazené. Změna zařazení nic nestahuje znovu.
- 15 českých webů v kategoriích Zpravodajství a Technologie přidá aplikace do nastavení sama, jednou po instalaci nebo po
  aktualizaci z verze 5 a starší (seznam je ve `Weby.VYCHOZI`). Po verzi 6, která je měla bez kategorií, je jen zařadí.
  Smazané se nevrátí.
- Řazení podle čtení: zdroje a slova z otevřených článků posunou podobné zprávy nejvýš o 10 míst nahoru, nic neskryjí.
  Působí po 20 otevřených článcích, počítá se jen v telefonu. V nastavení jde vypnout a historie čtení vymazat.
- Upozornění na nové zprávy k tématům, ve výchozím stavu vypnuté. Chodí po automatické obnově, nejvýš jedno na téma a jen
  na články mladší 12 hodin. První obnova po zapnutí si jen zapamatuje, co už vyšlo.
- Čtení nahlas: reproduktor na celé obrazovce čte nepřečtené zprávy otevřené záložky, i se zhasnutým displejem. V oznámení
  jde přeskočit na další nebo čtení zastavit, při hovoru a hlášení navigace se samo pozastaví. Přečtené i přeskočené
  zprávy zešednou, takže příště čtení pokračuje za nimi. Potřebuje v telefonu český hlas.
- Záloha nastavení do souboru, i s uloženými články. Obrázky a historie čtení v ní nejsou.
- Skrytá slova v nastavení: zprávy, které je mají v titulku, se neukážou. Slova do tří písmen musí sedět celá, u delších
  stačí začátek slova.

## Jak to funguje

- Obnova běží každých 30 minut na Wi-Fi, na mobilních datech tlačítkem ve widgetu. Interval (15 minut až 4 hodiny)
  i mobilní data jdou změnit v nastavení. Když telefon spí, může Android obnovu odložit.
- Celá obrazovka (`CelaObrazovkaActivity`) kreslí stejné karty ze stejného úložiště a překresluje se spolu s widgetem.
  Zprávy starší než nastavený interval po otevření sama obnoví, na mobilních datech jen když je to povolené.
- Když se nestáhne některá rubrika nebo téma, zkusí se to ještě jednou, pak se přeskočí a stav řekne, co chybí.
- Widget a záložka Vše mají 40 zpráv, ostatní záložky aspoň 20, když tolik zpráv je. Dohromady nejvýš 120, protože na
  každou novou zprávu z Googlu je potřeba jeden dotaz. Články jen z mých webů se do toho nepočítají, mají vlastní strop
  300 a každý web nejvýš 20.
- První stažení 15 webů má kolem 60 MB, hlavně kvůli obrázkům. Potom se stahují jen nové články.
- Záloha za Google (`Weby.java`): když Google nejde načíst nebo má pauzu, vezmou se zprávy z RSS ČT24, iDNES,
  iROZHLASu, Novinek, Seznam Zpráv a Sport.cz. Stav to oznámí. Témata se hledají v titulcích a popisech.
- Čtení nahlas (`CteniService`) převádí hlas do souboru a přehrává ho samo. Android 17 totiž bez hlášení umlčí zvuk
  z pozadí každé aplikaci, která nemá službu v popředí, a hlasy běží v jiné aplikaci.
- `Zpravy.java` je jádro bez tříd Androidu: RSS Google Zpráv, adresa článku u vydavatele, značky `og:image`
  a `og:description` z hlavičky jeho stránky.
- Zjištění adresy vydavatele (`Zpravy.adresyVydavatelu`) je neoficiální. Když ho Google změní, aplikace
  přejde na zálohu a Google zkusí znovu za 6 hodin. Opravuje se jen tato metoda.
- Na Google jde nejvýš jeden dotaz za sekundu. Po chybě 429 se na něj 30 minut nic neposílá, články
  z mých webů se ale dotáhnou.
- iROZHLAS stahování stránek odmítá, začátky článků jsou z jeho vlastního RSS. Obrázky tam má jen široké 160 bodů, proto
  se neukazují.
- Každý článek se zjišťuje jen jednou, náhledy a zmenšené obrázky se drží 7 dní.
