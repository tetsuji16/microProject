function Select-LegacyFilenameEdit {
  param([object[]] $Controls)
  # The current Windows common file dialog nests Edit inside ComboBox inside
  # ComboBoxEx32. The edit and both containers carry the filename ID 0x47c.
  $Controls | Where-Object {
    $_.ClassName -eq 'Edit' -and
      ($_.Id -eq 0x480 -or
       ($_.Id -eq 0x47c -and $_.ParentClass -eq 'ComboBox' -and $_.ParentId -eq 0x47c) -or
       ($_.ParentClass -eq 'ComboBoxEx32' -and $_.ParentId -eq 0x47c) -or
       # The Save As dialog nests the filename Edit (ID 1001) inside a plain ComboBox.
       ($_.Id -eq 1001 -and $_.ParentClass -eq 'ComboBox'))
  }
}
