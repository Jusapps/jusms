# Inter, as packaged

`Inter-full.ttf` is the original variable font (opsz, wght). The app ships
`app/src/main/res/font/inter.ttf`, cut down from it to save about 570 KB:

- optical size fixed at 14 (text), weight kept as an axis, 400 to 700;
- Latin, Latin Extended, Greek, Cyrillic, punctuation, currency, arrows,
  symbols (other scripts use the phone's own fonts, as they always did);
- only the layout features text needs.

To rebuild it (fonttools):

    fonttools varLib.instancer Inter-full.ttf opsz=14 wght=400:700 -o inter_inst.ttf
    pyftsubset inter_inst.ttf --output-file=inter.ttf \
      --unicodes="U+0000-024F,U+0259,U+02B0-02FF,U+0300-036F,U+0370-03FF,U+0400-04FF,U+0500-052F,U+1E00-1EFF,U+2000-206F,U+2070-209F,U+20A0-20CF,U+2100-214F,U+2150-218F,U+2190-21FF,U+2200-22FF,U+2460-24FF,U+25A0-25FF,U+2600-26FF,U+2713-2717,U+FEFF,U+FFFD" \
      --layout-features="kern,liga,calt,ccmp,locl,mark,mkmk,tnum,case,frac,numr,dnom" \
      --name-IDs='*' --name-languages='*' --notdef-outline --no-hinting --desubroutinize
