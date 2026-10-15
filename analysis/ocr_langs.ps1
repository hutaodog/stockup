[Windows.Media.Ocr.OcrEngine,Windows.Foundation,ContentType=WindowsRuntime] | Out-Null
$langs = [Windows.Media.Ocr.OcrEngine]::AvailableRecognizerLanguages
foreach($l in $langs){ Write-Output ("LANG: " + $l.LanguageTag + " | " + $l.DisplayName) }
