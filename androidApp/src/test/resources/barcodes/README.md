# Barcode photos for ComicBarcodeDecoderTest

Every JPG or PNG in this folder is decoded by `testRealBarcodePhotos`, using the same ZXing
settings and rotation as the app's camera scanner. The test is skipped while the folder has no photos.

## File names

The name is the expected result, so a photo needs no other setup:

    <main code>_<add-on>_<description>.jpg
    <main code>_none_<description>.jpg      ← books printed without an add-on

- **Main code:** the 12 digits under the big barcode (13 if it's an EAN-13 that doesn't start with 0).
- **Add-on:** the 5 digits over the small barcode on the right, the 2 digits on a 1970s–80s newsstand
  book (FIX-101), or `none`.
- **Description:** optional, letters/digits/dashes only, to say why the photo is here.

Examples:

    759606095582_00111_absolute-batman-1-cover-a.jpg
    759606095582_00121_absolute-batman-1-cover-b.jpg
    071486022657_none_1987-newsstand.jpg
    071486024989_02_conan-the-barbarian-131-newsstand.jpg

## Taking the photo

- **Framing:** like the scanner's guide box. The barcode *and* the add-on fill about 60–80% of the
  photo's width, with a white margin on both sides about as wide as the add-on itself. Don't crop
  tight to the bars: ZXing needs that quiet zone to find where the barcode starts and ends.
- **Angle:** straight on, phone parallel to the cover, bars vertical. Turned 90° is fine too; the
  test tries both, as the scanner does.
- **Focus and light:** sharp enough that the thinnest bar is clearly separate, with no glare across
  the bars. A few deliberately hard photos (glossy glare, curved spine, slight blur) are worth having,
  as long as the camera scanner itself can read them.
- **Resolution:** the barcode should be at least ~600 px wide in the saved image. Shrink the whole
  photo to about 1600 px on its longest side; larger only slows the test and bloats the repo.

## Format

- **JPG or PNG.** Not HEIC (the iPhone default) or WebP: Java's image reader can't open them.
  On iPhone, set Settings → Camera → Formats → Most Compatible, or export as JPG.
- **Rotate the pixels, not just the tag.** Phones often save a sideways photo plus a "rotate me"
  note (EXIF orientation) that Java ignores. Cropping or rotating in a photo editor and saving fixes it.
- Colour or greyscale both work; the test converts to brightness like the camera's Y plane.

## Which comics to photograph

One photo per case is plenty: a modern Cover A, a variant cover (4th add-on digit 2 or more), a
second printing (5th digit 2 or more), an older book with no add-on, an EAN-13 if you have one, and
any comic the app has struggled to scan.
