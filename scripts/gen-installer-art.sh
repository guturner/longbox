#!/usr/bin/env bash
# Draw the Windows installer's two bitmaps from the Longbox logo. Needs ImageMagick 6 or 7.
# Usage: ./scripts/gen-installer-art.sh
#
# The sizes are fixed by WiX's dialogs: 493x312 behind the first and last page, 493x58 across the top of the others.
# Windows Installer draws its text and checkboxes over them, so the area behind those stays FACE, the colour Windows
# paints a dialog.
set -euo pipefail

cd "$(dirname "$0")/.."
LOGO=docs/img/logo_longbox-rainbow.png
BOX=shared/ui/src/commonMain/composeResources/drawable/longbox_logo.png
OUT=desktopApp/installer
FACE='#F0F0F0'
NAVY='#101522'
# The logo's stripes, top to bottom.
STRIPES=('#00A1E1' '#AD1CAC' '#CF0F2B' '#FF671B' '#FFC72B' '#78BE20')

IM=$(command -v magick || command -v convert)

# Drawn at 4x and scaled down, for smooth edges.
S=4
draw=()
for i in "${!STRIPES[@]}"; do
    top=$(((196 + i * 13) * S))
    bottom=$((top + 13 * S))
    draw+=(-fill "${STRIPES[$i]}" -draw "polygon 0,$top $((164 * S)),$((top - 92 * S)) $((164 * S)),$((bottom - 92 * S)) 0,$bottom")
done
"$IM" -size $((493 * S))x$((312 * S)) "xc:$FACE" \
    -fill "$NAVY" -draw "rectangle 0,0 $((164 * S - 1)),$((312 * S))" \
    "${draw[@]}" \
    \( "$BOX" -trim +repage -resize $((138 * S))x \) -gravity NorthWest -geometry +$((13 * S))+$((82 * S)) -composite \
    -filter Lanczos -resize 493x312! -alpha off -type TrueColor "BMP3:$OUT/dialog.bmp"

"$IM" -size 493x58 "xc:$FACE" \
    \( "$LOGO" -trim +repage -filter Lanczos -resize x44 \) -gravity East -geometry +10+0 -composite \
    -alpha off -type TrueColor "BMP3:$OUT/banner.bmp"

echo "Wrote $OUT/dialog.bmp and $OUT/banner.bmp"
