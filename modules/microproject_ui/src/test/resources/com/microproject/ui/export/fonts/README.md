# ASCII-only report PDF test font

`ascii-fixture.ttf` is an original synthetic TrueType test fixture, not a
redistributed font. It contains a space and one rectangular outline of varying
width and height for each printable ASCII code point (U+0021–U+007E). It has
no Unicode mappings beyond U+0020–U+007E. The OS/2 embedding flags are zero.
It is test-only and must not be shipped as an application font.

Regeneration: use Python fontTools' FontBuilder(1000, isTTF=True). Use glyph
order `.notdef`, `space`, then `uni%04X` for U+0021 through U+007E. For each
nonempty glyph at zero-based index i in that order, build a rectangle starting
at (100,100), with width 300+(i%9)*17 and height 400+(i%13)*19. Use advance
width 600, left bearing 0, ascent 800, descent -200, and family/full name
"microProject ASCII Fixture", regular style, PostScript name
"MicroProjectAsciiFixture", with no embedding restrictions. Set the head
creation/modification times to zero and disable timestamp recalculation.
