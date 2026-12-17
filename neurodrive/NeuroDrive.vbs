' NeuroDrive - lancement sans fenetre de console.
' Usage : wscript NeuroDrive.vbs [--arriere-plan] [autres options du serveur]
Option Explicit
Dim sh, fso, dossier, node, args, i, code
Set sh = CreateObject("WScript.Shell")
Set fso = CreateObject("Scripting.FileSystemObject")
dossier = fso.GetParentFolderName(WScript.ScriptFullName)
node = dossier & "\runtime\node.exe"
If Not fso.FileExists(node) Then node = "node.exe"
args = ""
For i = 0 To WScript.Arguments.Count - 1
  args = args & " " & WScript.Arguments(i)
Next
If InStr(1, args, "--arriere-plan", vbTextCompare) = 0 Then args = args & " --ouvrir"
sh.CurrentDirectory = dossier
On Error Resume Next
code = sh.Run("""" & node & """ """ & dossier & "\server\index.js""" & args, 0, False)
If Err.Number <> 0 Then
  MsgBox "NeuroDrive n'a pas pu demarrer : Node.js est introuvable." & vbCrLf & vbCrLf & _
    "Utilisez le paquet d'installation complet (avec le dossier runtime)," & vbCrLf & _
    "ou installez Node.js 18 ou plus recent : https://nodejs.org", vbExclamation, "NeuroDrive"
End If
