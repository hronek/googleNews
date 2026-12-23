# Moje zprávy

Lehká aplikace pro Android s widgetem, který nahrazuje Google Discover. Tlačítkem ve widgetu jdou stejné zprávy otevřít
přes celý displej. Výběr a pořadí zpráv bere z Google Zpráv (české vydání), obrázek a začátek článku si telefon stáhne
přímo od vydavatele. Google je v Česku od prosince 2022 u vydavatelů z EU neukazuje.

Jen pro osobní použití: podmínky RSS Google Zpráv jiné nedovolují, APK proto nikde nezveřejňovat.

## Sestavení

    pwsh -File C:\git\zpravy\sestav.ps1          # výsledek C:\git\zpravy\build\moje-zpravy.apk
    pwsh -File C:\git\zpravy\sestav.ps1 -Test    # předtím spustí testy jádra
    pwsh -File C:\git\zpravy\sestav.ps1 -Zive    # testy a měření na 40 skutečných článcích (asi minutu)

Potřebuje JDK 21 a Android SDK (build-tools 36.1.0, platforma 36), cesty jsou na začátku skriptu. Měření pouštět nejvýš
jednou za čas, Google po větším počtu dotazů z jedné adresy odpovídá chybou 429.

Podpisový klíč vznikne při prvním sestavení ve složce `C:\git\zpravy\klic`. Není v gitu a je potřeba ho zálohovat. Bez
něj nejde nainstalovanou aplikaci aktualizovat, jen odinstalovat a nainstalovat znovu. Při vydání nové verze zvýšit
`$verze` v `sestav.ps1`.

## Instalace na Galaxy S23 Ultra

1. Nastavení > Zabezpečení a soukromí > Automatický blokátor: dočasně vypnout.
2. Přenést APK do telefonu a otevřít ho v aplikaci Moje soubory (nebo `adb install -r build\moje-zpravy.apk`). Pak
   blokátor zase zapnout.
3. Podržet prst na ploše, přidat novou prázdnou stránku, na ni widget Moje zprávy a roztáhnout ho přes celou stránku.
4. V úpravách plochy přejet na stránku úplně vlevo a vypnout Discover. Stránku s widgetem přetáhnout na první místo a na
   původní hlavní stránce klepnout na ikonu domečku.
5. Víc místa pro widget: podržet prst na prázdném místě plochy > Nastavení > Zobrazit vyhledávání na domovské obrazovce,
   vypnout Vyhledávání (lišta Google) a widget roztáhnout dolů. Spodní řadu ikon umí skrýt jen Good Lock > Home Up.
6. Nastavení > Baterie > Limity používání na pozadí > Aplikace, které se nikdy neuspí: přidat Moje zprávy. Jinak může
   One UI automatickou obnovu časem zastavit.

## Jak to funguje

- Obnova běží každých 30 minut na Wi-Fi, na mobilních datech tlačítkem ve widgetu. Interval (15 minut až 4 hodiny)
  i mobilní data jdou změnit v nastavení. Když telefon spí, může Android obnovu odložit.
- Celá obrazovka (`CelaObrazovkaActivity`) kreslí stejné karty ze stejného úložiště a překresluje se spolu s widgetem.
- `Zpravy.java` je jádro bez tříd Androidu: RSS Google Zpráv, adresa článku u vydavatele, značky `og:image`
  a `og:description` z hlavičky jeho stránky.
- Zjištění adresy vydavatele (`Zpravy.adresyVydavatelu`) je neoficiální. Když ho Google změní, widget to oznámí a zůstanou
  titulky s odkazy přes Google. Opravuje se jen tato metoda.
- Na Google jde nejvýš jeden dotaz za sekundu. Po chybě 429 se na něj 30 minut nic neposílá.
- iROZHLAS stahování stránek odmítá, jeho náhledy jsou z jeho vlastního RSS. Starší články je mít nemusí.
- Každý článek se zjišťuje jen jednou, náhledy a zmenšené obrázky se drží 7 dní.
