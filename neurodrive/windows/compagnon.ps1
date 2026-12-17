<#
  NeuroDrive — compagnon Windows (PowerShell 5.1, Windows 10).

  Lancé par le serveur NeuroDrive (node) ; dialogue en lignes JSON sur l'entrée et la sortie standard.
  Rôles :
    - icône dans la zone de notification et son menu ;
    - messages flottants (au premier plan, sans voler le focus) : Commencer 5 min / Reporter / Ignorer ;
    - bandeau de session (objectif, minuteur, pause / reprise / fin) ;
    - temps d'inactivité clavier-souris ; application au premier plan UNIQUEMENT avec consentement ;
    - changement de bureau virtuel (raccourcis Ctrl+Win+Gauche/Droite, informations du registre).

  Aucune donnée n'est écrite sur le disque par ce script ; rien n'est envoyé sur le réseau.
#>
param(
  [string]$Icone = ''
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Windows.Forms
Add-Type -AssemblyName System.Drawing
[System.Windows.Forms.Application]::EnableVisualStyles()

Add-Type -ReferencedAssemblies System.Windows.Forms, System.Drawing -TypeDefinition @'
using System;
using System.Drawing;
using System.Runtime.InteropServices;
using System.Text;
using System.Windows.Forms;

/// Fenêtre toujours visible qui ne prend jamais le focus clavier (on peut cliquer ses boutons).
public class NdFenetre : Form {
    public NdFenetre() {
        FormBorderStyle = FormBorderStyle.None;
        ShowInTaskbar = false;
        TopMost = true;
        StartPosition = FormStartPosition.Manual;
        DoubleBuffered = true;
    }
    protected override bool ShowWithoutActivation { get { return true; } }
    protected override CreateParams CreateParams {
        get {
            CreateParams cp = base.CreateParams;
            cp.ExStyle |= 0x08000000 | 0x00000080 | 0x00000008; // NOACTIVATE | TOOLWINDOW | TOPMOST
            return cp;
        }
    }
    protected override void OnPaint(PaintEventArgs e) {
        base.OnPaint(e);
        using (Pen p = new Pen(Color.FromArgb(18, 56, 74), 1)) {
            e.Graphics.DrawRectangle(p, 0, 0, Width - 1, Height - 1);
        }
    }
}

public static class NdWin32 {
    [StructLayout(LayoutKind.Sequential)]
    struct LASTINPUTINFO { public uint cbSize; public uint dwTime; }
    [DllImport("user32.dll")] static extern bool GetLastInputInfo(ref LASTINPUTINFO plii);
    [DllImport("user32.dll")] static extern IntPtr GetForegroundWindow();
    [DllImport("user32.dll")] static extern uint GetWindowThreadProcessId(IntPtr hWnd, out uint pid);
    [DllImport("user32.dll", CharSet = CharSet.Unicode)] static extern int GetWindowText(IntPtr hWnd, StringBuilder s, int n);
    [DllImport("user32.dll")] static extern void keybd_event(byte vk, byte scan, uint flags, UIntPtr extra);
    [DllImport("user32.dll")] public static extern bool ReleaseCapture();
    [DllImport("user32.dll")] public static extern IntPtr SendMessage(IntPtr hWnd, int msg, int wParam, int lParam);

    public static uint InactifSec() {
        LASTINPUTINFO l = new LASTINPUTINFO();
        l.cbSize = (uint)Marshal.SizeOf(l);
        if (!GetLastInputInfo(ref l)) return 0;
        return unchecked((uint)Environment.TickCount - l.dwTime) / 1000;
    }
    public static uint PidPremierPlan() {
        uint pid;
        GetWindowThreadProcessId(GetForegroundWindow(), out pid);
        return pid;
    }
    public static string TitrePremierPlan() {
        StringBuilder sb = new StringBuilder(512);
        GetWindowText(GetForegroundWindow(), sb, 512);
        return sb.ToString();
    }
    /// Combinaison Ctrl+Win+flèche (bureaux virtuels) ou Ctrl+Win+D (nouveau bureau).
    public static void CtrlWin(byte touche) {
        const uint EXT = 0x1, UP = 0x2;
        bool fleche = touche == 0x25 || touche == 0x27;
        keybd_event(0x11, 0, 0, UIntPtr.Zero);
        keybd_event(0x5B, 0, EXT, UIntPtr.Zero);
        keybd_event(touche, 0, fleche ? EXT : 0, UIntPtr.Zero);
        keybd_event(touche, 0, (fleche ? EXT : 0) | UP, UIntPtr.Zero);
        keybd_event(0x5B, 0, EXT | UP, UIntPtr.Zero);
        keybd_event(0x11, 0, UP, UIntPtr.Zero);
    }
    /// Permet de déplacer une fenêtre sans bordure en la saisissant.
    public static void Deplacer(IntPtr h) {
        ReleaseCapture();
        SendMessage(h, 0xA1, 0x2, 0);
    }
}
'@

# ------------------------------------------------------------------ Couleurs et polices
$C = @{
  Marine  = [System.Drawing.Color]::FromArgb(18, 56, 74)
  Sarcelle = [System.Drawing.Color]::FromArgb(15, 124, 126)
  Texte   = [System.Drawing.Color]::FromArgb(40, 46, 52)
  Doux    = [System.Drawing.Color]::FromArgb(96, 108, 118)
  Fond    = [System.Drawing.Color]::FromArgb(250, 251, 251)
  Bordure = [System.Drawing.Color]::FromArgb(200, 208, 214)
  Blanc   = [System.Drawing.Color]::White
}
$PoliceTitre = New-Object System.Drawing.Font('Segoe UI', 10.5, [System.Drawing.FontStyle]::Bold)
$PoliceTexte = New-Object System.Drawing.Font('Segoe UI', 9.5)
$PoliceBouton = New-Object System.Drawing.Font('Segoe UI', 9)
$PoliceMinuteur = New-Object System.Drawing.Font('Segoe UI Semibold', 12)

# ------------------------------------------------------------------ Protocole
function Envoyer($obj) {
  $json = ConvertTo-Json -InputObject $obj -Compress -Depth 5
  $sb = New-Object System.Text.StringBuilder
  foreach ($ch in $json.ToCharArray()) {
    $n = [int]$ch
    if ($n -gt 126) { [void]$sb.Append('\u').Append($n.ToString('x4')) } else { [void]$sb.Append($ch) }
  }
  try { [Console]::Out.WriteLine($sb.ToString()); [Console]::Out.Flush() } catch { }
}

function Journaliser($texte) { Envoyer @{ evt = 'erreur'; detail = [string]$texte } }

# ------------------------------------------------------------------ Zone de notification
$script:suspendus = $false
$icone = New-Object System.Windows.Forms.NotifyIcon
try {
  if ($Icone -and (Test-Path -LiteralPath $Icone)) { $icone.Icon = New-Object System.Drawing.Icon($Icone) }
  else { $icone.Icon = [System.Drawing.SystemIcons]::Information }
} catch { $icone.Icon = [System.Drawing.SystemIcons]::Information }
$icone.Text = 'NeuroDrive'

$menu = New-Object System.Windows.Forms.ContextMenuStrip
function AjouterMenu($libelle, $action, [bool]$gras = $false) {
  $item = New-Object System.Windows.Forms.ToolStripMenuItem($libelle)
  $item.Tag = $action
  if ($gras) { $item.Font = New-Object System.Drawing.Font($item.Font, [System.Drawing.FontStyle]::Bold) }
  $item.Add_Click({ Envoyer @{ evt = 'menu'; action = [string]$this.Tag } })
  [void]$menu.Items.Add($item)
  return $item
}
[void](AjouterMenu 'Ouvrir NeuroDrive' 'ouvrir' $true)
[void](AjouterMenu 'Commencer 5 minutes' 'commencer5')
[void](AjouterMenu "Je n’arrive pas à commencer" 'bloque')
[void]$menu.Items.Add((New-Object System.Windows.Forms.ToolStripSeparator))
$itemSuspendre = AjouterMenu 'Suspendre les messages pendant 1 heure' 'suspendre'
$itemReprendre = AjouterMenu 'Réactiver les messages' 'reprendre'
$itemReprendre.Visible = $false
[void]$menu.Items.Add((New-Object System.Windows.Forms.ToolStripSeparator))
[void](AjouterMenu 'Quitter NeuroDrive' 'quitter')
$icone.ContextMenuStrip = $menu
$icone.Add_MouseClick({ param($s, $e) if ($e.Button -eq [System.Windows.Forms.MouseButtons]::Left) { Envoyer @{ evt = 'menu'; action = 'ouvrir' } } })
$icone.Visible = $true

function MajSuspension([bool]$valeur) {
  $script:suspendus = $valeur
  $itemSuspendre.Visible = -not $valeur
  $itemReprendre.Visible = $valeur
  $icone.Text = $(if ($valeur) { 'NeuroDrive — messages suspendus' } else { 'NeuroDrive' })
}

# ------------------------------------------------------------------ Messages flottants
$script:messages = [ordered]@{}
$script:voix = $null

function Parler($texte) {
  try {
    if (-not $script:voix) {
      Add-Type -AssemblyName System.Speech
      $script:voix = New-Object System.Speech.Synthesis.SpeechSynthesizer
      $fr = $script:voix.GetInstalledVoices() | Where-Object { $_.Enabled -and $_.VoiceInfo.Culture.Name -like 'fr*' } | Select-Object -First 1
      if ($fr) { $script:voix.SelectVoice($fr.VoiceInfo.Name) }
    }
    $script:voix.SpeakAsyncCancelAll()
    [void]$script:voix.SpeakAsync([string]$texte)
  } catch { }
}

function PlacerMessages {
  $zone = [System.Windows.Forms.Screen]::PrimaryScreen.WorkingArea
  $y = $zone.Bottom - 12
  foreach ($f in @($script:messages.Values)) {
    $y -= $f.Height
    $f.Location = New-Object System.Drawing.Point(($zone.Right - $f.Width - 12), $y)
    $y -= 10
  }
}

function FermerMessage([string]$id) {
  if ($script:messages.Contains($id)) {
    $f = $script:messages[$id]
    $script:messages.Remove($id)
    try { $f.Close(); $f.Dispose() } catch { }
    PlacerMessages
  }
}

function Repondre([string]$id, [string]$bouton) {
  if ($script:messages.Contains($id)) {
    Envoyer @{ evt = 'reponse'; id = $id; bouton = $bouton }
    FermerMessage $id
  }
}

function NouveauBouton($texte, $principal) {
  $b = New-Object System.Windows.Forms.Button
  $b.Text = $texte
  $b.Font = $PoliceBouton
  $b.FlatStyle = [System.Windows.Forms.FlatStyle]::Flat
  $b.AutoSize = $true
  $b.AutoSizeMode = [System.Windows.Forms.AutoSizeMode]::GrowAndShrink
  $b.Padding = New-Object System.Windows.Forms.Padding(8, 2, 8, 2)
  $b.Margin = New-Object System.Windows.Forms.Padding(0, 0, 8, 0)
  $b.Cursor = [System.Windows.Forms.Cursors]::Hand
  $b.TabStop = $false
  if ($principal) {
    $b.BackColor = $C.Sarcelle; $b.ForeColor = $C.Blanc; $b.FlatAppearance.BorderColor = $C.Sarcelle
  } else {
    $b.BackColor = $C.Blanc; $b.ForeColor = $C.Texte; $b.FlatAppearance.BorderColor = $C.Bordure
  }
  return $b
}

function AfficherMessage($m) {
  $id = [string]$m.id
  if ($script:messages.Contains($id)) { return }
  while ($script:messages.Count -ge 3) { $premier = @($script:messages.Keys)[0]; Repondre $premier 'expire' }

  $f = New-Object NdFenetre
  $f.BackColor = $C.Fond
  $f.Width = 380
  $f.Padding = New-Object System.Windows.Forms.Padding(16, 12, 12, 12)
  $f.Tag = @{ id = $id; expire = (Get-Date).AddSeconds([Math]::Max(10, [int]$m.duree)) }

  $titre = New-Object System.Windows.Forms.Label
  $titre.Text = [string]$m.titre
  $titre.Font = $PoliceTitre
  $titre.ForeColor = $C.Marine
  $titre.AutoSize = $false
  $titre.SetBounds(16, 12, 318, 22)

  $fermer = New-Object System.Windows.Forms.Label
  $fermer.Text = '×'
  $fermer.Font = New-Object System.Drawing.Font('Segoe UI', 12)
  $fermer.ForeColor = $C.Doux
  $fermer.Cursor = [System.Windows.Forms.Cursors]::Hand
  $fermer.SetBounds(348, 6, 24, 24)
  $fermer.Tag = $id
  $fermer.Add_Click({ Repondre ([string]$this.Tag) 'ignorer' })

  $texte = New-Object System.Windows.Forms.Label
  $texte.Text = [string]$m.texte
  $texte.Font = $PoliceTexte
  $texte.ForeColor = $C.Texte
  $texte.AutoSize = $false
  $mesure = [System.Windows.Forms.TextRenderer]::MeasureText([string]$m.texte, $PoliceTexte, (New-Object System.Drawing.Size(346, 2000)), [System.Windows.Forms.TextFormatFlags]::WordBreak)
  $texte.SetBounds(16, 38, 350, ($mesure.Height + 4))

  $barre = New-Object System.Windows.Forms.FlowLayoutPanel
  $barre.FlowDirection = [System.Windows.Forms.FlowDirection]::LeftToRight
  $barre.WrapContents = $false
  $barre.Size = New-Object System.Drawing.Size(350, 32)
  $boutons = @($m.boutons)
  if (-not $boutons -or $boutons.Count -eq 0) { $boutons = @(@{ id = 'commencer'; libelle = 'Commencer 5 min' }, @{ id = 'reporter'; libelle = 'Reporter' }, @{ id = 'ignorer'; libelle = 'Ignorer' }) }
  foreach ($bt in $boutons) {
    $b = NouveauBouton ([string]$bt.libelle) ($bt.id -eq 'commencer')
    $b.Tag = @{ id = $id; bouton = [string]$bt.id }
    $b.Add_Click({ Repondre ([string]$this.Tag.id) ([string]$this.Tag.bouton) })
    [void]$barre.Controls.Add($b)
  }
  $f.Controls.AddRange(@($titre, $fermer, $texte, $barre))
  $barre.Location = New-Object System.Drawing.Point(16, ($texte.Bottom + 12))
  $f.Height = $barre.Bottom + 14

  $script:messages[$id] = $f
  PlacerMessages
  $f.Show()
  if ($m.voix) { Parler ("{0}. {1}" -f $m.titre, $m.texte) }
}

# ------------------------------------------------------------------ Bandeau de session
$script:bandeau = $null
$script:bandeauEtat = $null

function CreerBandeau {
  $f = New-Object NdFenetre
  $f.BackColor = $C.Marine
  $f.Size = New-Object System.Drawing.Size(600, 44)
  $zone = [System.Windows.Forms.Screen]::PrimaryScreen.WorkingArea
  $f.Location = New-Object System.Drawing.Point(([int]($zone.Left + ($zone.Width - 600) / 2)), ($zone.Top + 6))

  $poignee = New-Object System.Windows.Forms.Label
  $poignee.Text = '⋮⋮'
  $poignee.ForeColor = [System.Drawing.Color]::FromArgb(150, 180, 190)
  $poignee.Font = $PoliceTexte
  $poignee.Cursor = [System.Windows.Forms.Cursors]::SizeAll
  $poignee.SetBounds(6, 12, 18, 20)
  $poignee.Add_MouseDown({ [NdWin32]::Deplacer($this.FindForm().Handle) })

  $phase = New-Object System.Windows.Forms.Label
  $phase.Name = 'phase'
  $phase.ForeColor = [System.Drawing.Color]::FromArgb(160, 220, 220)
  $phase.Font = $PoliceBouton
  $phase.SetBounds(26, 4, 110, 16)

  $minuteur = New-Object System.Windows.Forms.Label
  $minuteur.Name = 'minuteur'
  $minuteur.ForeColor = $C.Blanc
  $minuteur.Font = $PoliceMinuteur
  $minuteur.SetBounds(26, 19, 110, 22)

  $objectif = New-Object System.Windows.Forms.Label
  $objectif.Name = 'objectif'
  $objectif.ForeColor = $C.Blanc
  $objectif.Font = $PoliceTexte
  $objectif.AutoEllipsis = $true
  $objectif.SetBounds(138, 13, 250, 20)
  $objectif.Cursor = [System.Windows.Forms.Cursors]::Hand
  $objectif.Add_Click({ Envoyer @{ evt = 'bandeau'; action = 'ouvrir' } })

  $bPause = NouveauBouton 'Pause' $false
  $bPause.Name = 'pause'
  $bPause.AutoSize = $false
  $bPause.SetBounds(392, 9, 92, 26)
  $bPause.Add_Click({
    $etat = $script:bandeauEtat
    $action = $(if ($etat -and ($etat.enPause -or $etat.phase -eq 'attente')) { 'reprendre' } else { 'pause' })
    Envoyer @{ evt = 'bandeau'; action = $action }
  })

  $bFin = NouveauBouton 'Terminer' $false
  $bFin.AutoSize = $false
  $bFin.SetBounds(490, 9, 78, 26)
  $bFin.Add_Click({ Envoyer @{ evt = 'bandeau'; action = 'terminer' } })

  $bMasquer = New-Object System.Windows.Forms.Label
  $bMasquer.Text = '—'
  $bMasquer.ForeColor = [System.Drawing.Color]::FromArgb(150, 180, 190)
  $bMasquer.Font = $PoliceTexte
  $bMasquer.Cursor = [System.Windows.Forms.Cursors]::Hand
  $bMasquer.SetBounds(574, 10, 20, 22)
  $bMasquer.Add_Click({ $this.FindForm().Hide() })

  $f.Controls.AddRange(@($poignee, $phase, $minuteur, $objectif, $bPause, $bFin, $bMasquer))
  return $f
}

function Controle($nom) { return $script:bandeau.Controls.Find($nom, $false)[0] }

function MajMinuteur {
  $e = $script:bandeauEtat
  if (-not $script:bandeau -or -not $e) { return }
  $reste = [int]$e.restantSec
  if (-not $e.enPause -and $e.finMs) {
    $reste = [int][Math]::Max(0, [Math]::Round(([double]$e.finMs - [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds()) / 1000))
  }
  $libelle = switch ([string]$e.phase) { 'travail' { 'Concentration' } 'pause' { 'Pause' } 'attente' { 'Cycle terminé' } default { '' } }
  if ($e.enPause) { $libelle = 'En pause' }
  (Controle 'phase').Text = $libelle
  (Controle 'minuteur').Text = $(if ($e.phase -eq 'attente') { '✓' } else { '{0:00}:{1:00}' -f [Math]::Floor($reste / 60), ($reste % 60) })
  (Controle 'pause').Text = $(if ($e.enPause) { 'Reprendre' } elseif ($e.phase -eq 'attente') { 'Continuer' } else { 'Pause' })
}

function AfficherBandeau($b) {
  if (-not $script:bandeau) { $script:bandeau = CreerBandeau }
  $script:bandeauEtat = $b
  (Controle 'objectif').Text = [string]$b.objectif
  MajMinuteur
  if (-not $script:bandeau.Visible) { $script:bandeau.Show() }
}

function MasquerBandeau {
  $script:bandeauEtat = $null
  if ($script:bandeau) { $script:bandeau.Hide() }
}

# ------------------------------------------------------------------ Bureaux virtuels
function LireBureaux {
  $base = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Explorer'
  $ids = @()
  try {
    $brut = (Get-ItemProperty -LiteralPath "$base\VirtualDesktops" -Name VirtualDesktopIDs -ErrorAction Stop).VirtualDesktopIDs
    for ($i = 0; $i + 16 -le $brut.Length; $i += 16) { $ids += New-Object Guid (, [byte[]]$brut[$i..($i + 15)]) }
  } catch { }
  $courant = $null
  $sid = [System.Diagnostics.Process]::GetCurrentProcess().SessionId
  foreach ($cle in @("$base\SessionInfo\$sid\VirtualDesktops", "$base\VirtualDesktops")) {
    try {
      $b = (Get-ItemProperty -LiteralPath $cle -Name CurrentVirtualDesktop -ErrorAction Stop).CurrentVirtualDesktop
      if ($b) { $courant = New-Object Guid (, [byte[]]$b); break }
    } catch { }
  }
  $noms = @()
  for ($i = 0; $i -lt $ids.Count; $i++) {
    $nom = ''
    try { $nom = (Get-ItemProperty -LiteralPath ("$base\VirtualDesktops\Desktops\{" + $ids[$i].ToString().ToUpper() + "}") -Name Name -ErrorAction Stop).Name } catch { }
    $noms += [string]$nom
  }
  $index = 0
  if ($courant) { for ($i = 0; $i -lt $ids.Count; $i++) { if ($ids[$i] -eq $courant) { $index = $i } } }
  return @{ nombre = [Math]::Max(1, $ids.Count); courant = $index; noms = $noms }
}

function BasculerBureau($m) {
  $info = LireBureaux
  $cible = -1
  if ($m.nom) {
    for ($i = 0; $i -lt $info.noms.Count; $i++) { if ($info.noms[$i] -and $info.noms[$i].Trim().ToLower() -eq ([string]$m.nom).Trim().ToLower()) { $cible = $i } }
  }
  if ($cible -lt 0 -and $m.numero) { $cible = [int]$m.numero - 1 }
  if ($cible -lt 0) { return @{ ok = $false; detail = 'aucun bureau virtuel indiqué' } }
  $cree = 0
  if ($cible -ge $info.nombre) {
    $manque = $cible - $info.nombre + 1
    if ($manque -gt 3) { return @{ ok = $false; detail = "le bureau $($cible + 1) n'existe pas (il y en a $($info.nombre)) : créez-le avec Win+Tab" } }
    # Se placer sur le dernier bureau, puis en créer (Ctrl+Win+D bascule sur le nouveau bureau).
    for ($k = $info.courant; $k -lt $info.nombre - 1; $k++) { [NdWin32]::CtrlWin(0x27); Start-Sleep -Milliseconds 160 }
    for ($k = 0; $k -lt $manque; $k++) { [NdWin32]::CtrlWin(0x44); Start-Sleep -Milliseconds 350; $cree++ }
  } else {
    $delta = $cible - $info.courant
    $touche = $(if ($delta -gt 0) { 0x27 } else { 0x25 })
    for ($k = 0; $k -lt [Math]::Abs($delta); $k++) { [NdWin32]::CtrlWin($touche); Start-Sleep -Milliseconds 160 }
  }
  Start-Sleep -Milliseconds 250
  $apres = LireBureaux
  $libelle = $(if ($apres.noms.Count -gt $cible -and $apres.noms[$cible]) { "« $($apres.noms[$cible]) »" } else { "n° $($cible + 1)" })
  if ($apres.courant -eq $cible) {
    return @{ ok = $true; detail = $(if ($cree) { "bureau $libelle créé et affiché" } else { "bureau $libelle affiché" }) }
  }
  return @{ ok = $true; detail = "raccourci envoyé vers le bureau $libelle (vérification impossible)" }
}

# ------------------------------------------------------------------ Observation (consentie)
$script:surveillance = @{ inactivite = $false; premierPlan = $false; titres = $false }
$minuteurObservation = New-Object System.Windows.Forms.Timer
$minuteurObservation.Interval = 20000
$minuteurObservation.Add_Tick({
  try {
    $s = $script:surveillance
    $obs = @{ evt = 'activite'; inactifSec = [int][NdWin32]::InactifSec() }
    if ($s.premierPlan) {
      $pid0 = [NdWin32]::PidPremierPlan()
      $nom = ''
      try { $nom = (Get-Process -Id $pid0 -ErrorAction Stop).ProcessName } catch { }
      $obs.processus = [string]$nom
      if ($s.titres) { $obs.titre = [string][NdWin32]::TitrePremierPlan() }
    }
    Envoyer $obs
  } catch { }
})

function ConfigurerSurveillance($m) {
  $script:surveillance = @{ inactivite = [bool]$m.inactivite; premierPlan = [bool]$m.premierPlan; titres = [bool]$m.titres }
  $intervalle = [Math]::Max(5, [int]$m.intervalle)
  $minuteurObservation.Interval = $intervalle * 1000
  if ($script:surveillance.inactivite -or $script:surveillance.premierPlan) { $minuteurObservation.Start() } else { $minuteurObservation.Stop() }
}

# ------------------------------------------------------------------ Boucle principale
$script:contexte = New-Object System.Windows.Forms.ApplicationContext

function Quitter {
  try { $minuteurEntree.Stop(); $minuteurSecondes.Stop(); $minuteurObservation.Stop() } catch { }
  foreach ($id in @($script:messages.Keys)) { FermerMessage $id }
  if ($script:bandeau) { try { $script:bandeau.Close() } catch { } }
  $icone.Visible = $false
  $icone.Dispose()
  $script:contexte.ExitThread()
}

function Traiter([string]$ligne) {
  $m = $null
  try { $m = ConvertFrom-Json -InputObject $ligne } catch { return }
  try {
    switch ([string]$m.cmd) {
      'message' { AfficherMessage $m }
      'fermerMessage' { FermerMessage ([string]$m.id) }
      'bandeau' { AfficherBandeau $m }
      'bandeauMasquer' { MasquerBandeau }
      'surveillance' { ConfigurerSurveillance $m }
      'rappelsSuspendus' { MajSuspension ([bool]$m.valeur) }
      'bureau' {
        $r = BasculerBureau $m
        Envoyer @{ evt = 'bureau'; reqId = [string]$m.reqId; ok = [bool]$r.ok; detail = [string]$r.detail }
      }
      'quitter' { Quitter }
    }
  } catch {
    Journaliser ("{0} : {1}" -f $m.cmd, $_.Exception.Message)
    if ($m.reqId) { Envoyer @{ evt = 'reponseErreur'; reqId = [string]$m.reqId; ok = $false; detail = $_.Exception.Message } }
  }
}

$entree = New-Object System.IO.StreamReader([Console]::OpenStandardInput(), (New-Object System.Text.UTF8Encoding($false)))
$script:lecture = $entree.ReadLineAsync()
$minuteurEntree = New-Object System.Windows.Forms.Timer
$minuteurEntree.Interval = 100
$minuteurEntree.Add_Tick({
  try {
    while ($script:lecture -and $script:lecture.IsCompleted) {
      if ($script:lecture.IsFaulted) { Quitter; return }
      $ligne = $script:lecture.Result
      if ($null -eq $ligne) { Quitter; return }   # NeuroDrive s'est arrêté : on retire l'icône
      $script:lecture = $entree.ReadLineAsync()
      if ($ligne.Trim()) { Traiter $ligne }
    }
  } catch { Quitter }
})

$minuteurSecondes = New-Object System.Windows.Forms.Timer
$minuteurSecondes.Interval = 1000
$minuteurSecondes.Add_Tick({
  try {
    MajMinuteur
    $maintenant = Get-Date
    foreach ($id in @($script:messages.Keys)) {
      $f = $script:messages[$id]
      if ($f -and $f.Tag.expire -lt $maintenant) { Repondre $id 'expire' }
    }
  } catch { }
})

$minuteurEntree.Start()
$minuteurSecondes.Start()
Envoyer @{ evt = 'pret'; ps = $PSVersionTable.PSVersion.ToString() }
[System.Windows.Forms.Application]::Run($script:contexte)
[Environment]::Exit(0)
