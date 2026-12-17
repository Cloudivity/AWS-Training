<#
  NeuroDrive — dictée locale (reconnaissance vocale Windows, hors connexion).
  Écoute le micro jusqu'à un silence (ou la durée maximale), puis écrit une ligne JSON :
    {"ok":true,"texte":"..."}  ou  {"ok":false,"detail":"..."}
  Le son est traité en mémoire par Windows : rien n'est enregistré sur le disque.
#>
param(
  [string]$Langue = 'fr-FR',
  [int]$Duree = 15
)
$ErrorActionPreference = 'Stop'

function Sortie($obj) {
  $json = ConvertTo-Json -InputObject $obj -Compress
  $sb = New-Object System.Text.StringBuilder
  foreach ($ch in $json.ToCharArray()) {
    $n = [int]$ch
    if ($n -gt 126) { [void]$sb.Append('\u').Append($n.ToString('x4')) } else { [void]$sb.Append($ch) }
  }
  [Console]::Out.WriteLine($sb.ToString())
}

try {
  Add-Type -AssemblyName System.Speech
  $installes = @([System.Speech.Recognition.SpeechRecognitionEngine]::InstalledRecognizers())
  $info = $installes | Where-Object { $_.Culture.Name -eq $Langue } | Select-Object -First 1
  if (-not $info) { $info = $installes | Where-Object { $_.Culture.TwoLetterISOLanguageName -eq $Langue.Substring(0, 2) } | Select-Object -First 1 }
  if (-not $info) {
    Sortie @{ ok = $false; detail = "Aucun moteur de reconnaissance vocale « $Langue » n’est installé sur Windows (Paramètres › Heure et langue › Voix). Vous pouvez saisir le texte au clavier." }
    exit 0
  }
  $moteur = New-Object System.Speech.Recognition.SpeechRecognitionEngine($info)
  $moteur.LoadGrammar((New-Object System.Speech.Recognition.DictationGrammar))
  $moteur.SetInputToDefaultAudioDevice()
  $moteur.InitialSilenceTimeout = [TimeSpan]::FromSeconds(7)
  $moteur.EndSilenceTimeout = [TimeSpan]::FromSeconds(1.2)
  $moteur.BabbleTimeout = [TimeSpan]::FromSeconds(0)
  $morceaux = New-Object System.Collections.Generic.List[string]
  $fin = (Get-Date).AddSeconds([Math]::Max(3, [Math]::Min(60, $Duree)))
  while ((Get-Date) -lt $fin) {
    $reste = $fin - (Get-Date)
    if ($morceaux.Count -gt 0) { $moteur.InitialSilenceTimeout = [TimeSpan]::FromSeconds(2.5) }
    $r = $moteur.Recognize($reste)
    if ($null -eq $r) { break }   # silence : fin de la dictée
    if ($r.Text) { $morceaux.Add($r.Text) }
  }
  $moteur.Dispose()
  $texte = ($morceaux -join ' ').Trim()
  if ($texte) { Sortie @{ ok = $true; texte = $texte; moteur = $info.Culture.Name } }
  else { Sortie @{ ok = $false; detail = "Rien n’a été reconnu. Parlez après le signal, ou saisissez le texte." } }
} catch {
  $msg = $_.Exception.Message
  if ($msg -match 'audio|device|périphérique') { $msg = "Micro introuvable ou indisponible ($msg)." }
  Sortie @{ ok = $false; detail = $msg }
}
