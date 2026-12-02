package fr.memovocal.transcription

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/**
 * Télécharge, installe et supprime les modèles de reconnaissance vocale Vosk.
 * Chaque modèle est décompressé dans `<dossier>/<nom du modèle>/`.
 */
class GestionnaireModeles(
    private val dossier: File,
    private val dossierCache: File,
) {
    private val _installes = MutableStateFlow(lireInstalles())

    /** Langues dont le modèle est prêt à l'emploi. */
    val installes: StateFlow<Set<LangueTranscription>> = _installes.asStateFlow()

    fun dossierModele(langue: LangueTranscription) = File(dossier, langue.modele)

    fun estInstalle(langue: LangueTranscription): Boolean =
        File(dossierModele(langue), MARQUEUR).exists()

    /** Télécharge puis installe le modèle de [langue]. [progression] reçoit une valeur entre 0 et 1. */
    suspend fun telecharger(langue: LangueTranscription, progression: (Float) -> Unit) {
        dossierCache.mkdirs()
        val zip = File(dossierCache, "${langue.modele}.zip")
        try {
            var url = URL(langue.url)
            var connexion: HttpURLConnection
            var redirections = 0
            while (true) {
                connexion = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20_000
                    readTimeout = 30_000
                    instanceFollowRedirects = true
                }
                val code = connexion.responseCode
                if (code in 300..399 && redirections < 5) {
                    val suivante = connexion.getHeaderField("Location") ?: break
                    url = URL(url, suivante)
                    connexion.disconnect()
                    redirections++
                    continue
                }
                if (code != HttpURLConnection.HTTP_OK) {
                    connexion.disconnect()
                    throw IOException("Téléchargement du modèle impossible (HTTP $code).")
                }
                break
            }
            val total = connexion.contentLengthLong.takeIf { it > 0 } ?: (langue.tailleMo * 1_000_000L)
            connexion.inputStream.use { entree ->
                zip.outputStream().use { sortie ->
                    val tampon = ByteArray(64 * 1024)
                    var lu = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = entree.read(tampon)
                        if (n < 0) break
                        sortie.write(tampon, 0, n)
                        lu += n
                        progression((lu.toFloat() / total).coerceIn(0f, 0.99f))
                    }
                }
            }
            connexion.disconnect()
            installerDepuisZip(langue, zip)
            progression(1f)
        } finally {
            zip.delete()
        }
    }

    /** Décompresse une archive de modèle Vosk et la rend disponible pour [langue]. */
    fun installerDepuisZip(langue: LangueTranscription, zip: File) {
        dossier.mkdirs()
        val temporaire = File(dossier, ".installation-${langue.modele}")
        temporaire.deleteRecursively()
        temporaire.mkdirs()
        val racineCanonique = temporaire.canonicalPath + File.separator
        ZipInputStream(zip.inputStream().buffered()).use { flux ->
            while (true) {
                val entree = flux.nextEntry ?: break
                val cible = File(temporaire, entree.name)
                // Protection contre les chemins sortant du dossier (« zip slip »).
                if (!cible.canonicalPath.startsWith(racineCanonique)) {
                    throw IOException("Archive de modèle invalide.")
                }
                if (entree.isDirectory) {
                    cible.mkdirs()
                } else {
                    cible.parentFile?.mkdirs()
                    cible.outputStream().use { flux.copyTo(it) }
                }
            }
        }
        // Les archives Vosk contiennent un dossier racine portant le nom du modèle.
        val contenu = temporaire.listFiles().orEmpty()
        val racineModele = contenu.singleOrNull { it.isDirectory } ?: temporaire
        if (!File(racineModele, "am").exists() && !File(racineModele, "conf").exists()) {
            temporaire.deleteRecursively()
            throw IOException("L'archive ne contient pas de modèle Vosk.")
        }
        val destination = dossierModele(langue)
        destination.deleteRecursively()
        if (!racineModele.renameTo(destination)) {
            racineModele.copyRecursively(destination, overwrite = true)
        }
        temporaire.deleteRecursively()
        File(destination, MARQUEUR).writeText(langue.modele)
        _installes.value = lireInstalles()
    }

    fun supprimer(langue: LangueTranscription) {
        dossierModele(langue).deleteRecursively()
        _installes.value = lireInstalles()
    }

    fun tailleInstallee(langue: LangueTranscription): Long =
        dossierModele(langue).walkBottomUp().filter { it.isFile }.sumOf { it.length() }

    private fun lireInstalles(): Set<LangueTranscription> =
        LangueTranscription.entries.filter { estInstalle(it) }.toSet()

    private companion object {
        const val MARQUEUR = ".installe"
    }
}
