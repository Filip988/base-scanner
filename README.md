# Base Scanner (Fabric, Minecraft 26.3)

Mod kliencki: podczas eksploracji szuka baz i farm i pokazuje je na mapie. Klawisz **K** otwiera mapę.

## Skąd wziąć .jar
1. Zakładka **Actions** w tym repozytorium, ostatni przebieg **build** z zielonym znaczkiem.
2. Na dole, w sekcji **Artifacts**, pobierz `basescanner` i rozpakuj.
3. Plik `basescanner-0.4.1.jar` wrzuć do `.minecraft/mods` razem z **Fabric API dla 26.3**
   (wcześniej zainstaluj Fabric Loader dla 26.3).

## Obsługa
- przeciąganie: przesuwanie mapy, kółko: zoom (nad listą: przewijanie)
- lewy panel: typy, suwaki pewności i dystansu, sortowanie, gracze, logout spoty, wymiar, ustawienia
- **★** w szczegółach spotu dodaje go do ulubionych (widoczne zawsze, także w świecie)
- logout spot powstaje, gdy gracz z Twojego zasięgu wyjdzie z serwera; znika po jego powrocie
- kliknięcie znacznika lub pozycji w rankingu: powody oceny, kopiowanie współrzędnych, ukrywanie

## Co oznaczają liczby
- **Pewność** to punktacja poszlak, nie zmierzone prawdopodobieństwo.
- **Działa** rośnie, gdy w trakcie obserwacji coś się zmienia. Postój chwilę w pobliżu.
- Moby są widoczne tylko z bliska, więc farmy z mobami dostają pełną ocenę dopiero z niedaleka.

## Nowości w 0.3.0
- zakładka **Struktury** (romby na mapie), domyślnie wyłączona
- statusy: aktywna/działa, uśpiona, uszkodzona/ruina, nie wiadomo
- **Prowadź**: strzałka i odległość na ekranie
- **Skrzynie**: wyszukiwarka po zawartości skrzyń, które sam otworzysz
- własne nazwy i notatki ulubionych (**Edytuj**)
- **Trafione / Błąd**: oceny trafiają do `config/basescanner/oceny.tsv` (bez adresu serwera i współrzędnych)
- okienka powiadomień: róg, głośność i typy w **Opcje > Powiadomienia**

Progi można zmieniać w `config/basescanner/signatures.txt`.

Na publicznych serwerach taki mod jest zwykle zakazany. Sprawdź regulamin.

## 0.4.0: dokładniejsze wykrywanie
- Baza to wyposażenie (skrzynie, łóżka, piece, crafting...) połączone także przez maks. 2 puste chunki.
- XYZ wskazuje mechanizmy i wyposażenie, nie średnią wszystkich bloków.
- "Aktywna" wymaga pracy z ostatnich 15 minut bieżącej sesji.
- PPM na liście zaznacza wiele spotów; **K** zamyka mapę.
- **Opcje > Tryb debug**: pozycja surowa i z kotwic w karcie spotu i w `latest.log`.
