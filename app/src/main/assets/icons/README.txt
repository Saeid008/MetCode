Small pictures in the dropdown lists
====================================
Each list shows a small picture before the text of its items. You can replace any picture with your own file.
Rebuild the app after changing files.

Folder (inside assets/icons)   Used for                           File names
-----------------------------  ---------------------------------  ------------------------------------------
ww/                            present weather ww                 00.png ... 99.png
past/                          past weather W1 and W2             0.png ... 9.png
a3/                            type of pressure change a3         0.png ... 8.png and slash.png ("/")
e/                             E, ground state without snow       0.png ... 9.png and slash.png ("/")
eprime/                        E', ground state with snow         0.png ... 9.png and slash.png ("/")
n/                             N, total cloud amount              0.png ... 9.png, slash.png ("/"), TR.png

Picture size and background
---------------------------
Size       : 96 x 96 pixels (square). The app shows it about 28 dp wide, a little taller than the text.
Format     : PNG with a TRANSPARENT background (best). A .jpg or .jpeg file with the same name also works,
             but a JPG has no transparency, so it shows as a white square in dark mode. If both a .png and a .jpg
             of the same name exist, the .png is used.
Colour     : draw the symbol in a medium blue such as #3B82F6 (59,130,246); it is readable on the light and on the
             dark background. A black symbol would disappear in dark mode.
Missing    : a missing file is simply skipped (the item then shows only its text).

The pictures that come with the app were cut from the WMO symbol table (ww, W1W2, a3, E, E').
About twenty ww pictures (and past 0, 1, 2 and 3) are simple drawings, because the table photo was too faint there;
replace them with your own if you like.
