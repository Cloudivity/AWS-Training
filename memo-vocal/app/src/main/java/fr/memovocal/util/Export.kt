package fr.memovocal.util

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import fr.memovocal.donnees.Enregistrement
import fr.memovocal.resume.FormatResume
import java.io.File
import java.io.IOException

/** Partage et export des enregistrements vers les autres applications ou la mémoire du téléphone. */
object Export {

    private const val SOUS_DOSSIER = "Mémo vocal"

    fun partagerAudio(context: Context, enregistrement: Enregistrement, fichier: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fichiers", fichier)
        val envoi = Intent(Intent.ACTION_SEND)
            .setType("audio/mp4")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, enregistrement.titre)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(envoi, "Partager l'audio").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun partagerTexte(context: Context, sujet: String, texte: String) {
        val envoi = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, sujet)
            .putExtra(Intent.EXTRA_TEXT, texte)
        context.startActivity(Intent.createChooser(envoi, "Partager le texte").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** Copie l'audio dans Enregistrements (ou Musique) / Mémo vocal. Retourne le dossier de destination. */
    fun enregistrerAudioDansLeTelephone(context: Context, enregistrement: Enregistrement, fichier: File): String {
        val dossier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Environment.DIRECTORY_RECORDINGS
        } else {
            Environment.DIRECTORY_MUSIC
        }
        val valeurs = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, Formats.nomFichier(enregistrement.titre) + ".m4a")
            put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
            put(MediaStore.Audio.Media.TITLE, enregistrement.titre)
            put(MediaStore.Audio.Media.RELATIVE_PATH, "$dossier/$SOUS_DOSSIER")
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        ecrire(context, collection, valeurs) { sortie -> fichier.inputStream().use { it.copyTo(sortie) } }
        return "$dossier/$SOUS_DOSSIER"
    }

    /** Écrit titre, résumé et transcription dans Téléchargements / Mémo vocal. */
    fun enregistrerTexteDansLeTelephone(context: Context, enregistrement: Enregistrement): String {
        val valeurs = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, Formats.nomFichier(enregistrement.titre) + ".txt")
            put(MediaStore.Downloads.MIME_TYPE, "text/plain")
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$SOUS_DOSSIER")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        ecrire(context, collection, valeurs) { sortie -> sortie.write(texteComplet(enregistrement).toByteArray()) }
        return "${Environment.DIRECTORY_DOWNLOADS}/$SOUS_DOSSIER"
    }

    /** Document texte regroupant les informations, le résumé et la transcription. */
    fun texteComplet(e: Enregistrement): String = buildString {
        appendLine(e.titre)
        appendLine("${Formats.dateHeure(e.creeLe)} · ${Formats.dureeLongue(e.dureeMs)}")
        e.resume?.let { r ->
            appendLine()
            val format = FormatResume.entries.firstOrNull { it.name == r.format }?.libelle ?: r.format
            appendLine("=== Résumé ($format) ===")
            appendLine(r.texte)
        }
        e.transcription?.let { t ->
            appendLine()
            appendLine("=== Transcription ===")
            t.segments.forEach { appendLine("[${Formats.duree(it.debutMs)}] ${it.texte}") }
        }
    }

    fun texteTranscription(e: Enregistrement): String =
        e.transcription?.segments?.joinToString("\n") { "[${Formats.duree(it.debutMs)}] ${it.texte}" }.orEmpty()

    private fun ecrire(
        context: Context,
        collection: android.net.Uri,
        valeurs: ContentValues,
        contenu: (java.io.OutputStream) -> Unit,
    ) {
        val resolver = context.contentResolver
        val uri = resolver.insert(collection, valeurs) ?: throw IOException("Impossible de créer le fichier.")
        try {
            resolver.openOutputStream(uri)?.use(contenu) ?: throw IOException("Impossible d'écrire le fichier.")
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }
}
