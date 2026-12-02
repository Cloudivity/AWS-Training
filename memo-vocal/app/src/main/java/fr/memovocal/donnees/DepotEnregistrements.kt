package fr.memovocal.donnees

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.random.Random

/**
 * Stocke les enregistrements dans un dossier privé de l'application :
 * pour chaque enregistrement, un fichier audio `<id>.m4a` et ses métadonnées `<id>.json`
 * (titre, durée, transcription, résumé).
 *
 * Les méthodes font des accès disque : les appeler hors du thread principal.
 */
class DepotEnregistrements(val dossier: File) {

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }
    private val verrou = Any()
    private val _enregistrements = MutableStateFlow<List<Enregistrement>>(emptyList())

    /** Tous les enregistrements, du plus récent au plus ancien. */
    val enregistrements: StateFlow<List<Enregistrement>> = _enregistrements.asStateFlow()

    init {
        dossier.mkdirs()
    }

    /** Relit le dossier. Les fichiers de métadonnées illisibles sont ignorés. */
    fun charger() {
        synchronized(verrou) {
            val liste = dossier.listFiles { f -> f.isFile && f.name.endsWith(".json") }
                .orEmpty()
                .mapNotNull { f ->
                    runCatching { json.decodeFromString<Enregistrement>(f.readText()) }.getOrNull()
                }
            publier(liste)
        }
    }

    fun obtenir(id: String): Enregistrement? = _enregistrements.value.firstOrNull { it.id == id }

    fun fichierAudio(enregistrement: Enregistrement): File = File(dossier, enregistrement.fichierAudio)

    /** Prépare un identifiant et le fichier audio d'un nouvel enregistrement. */
    fun nouveauFichier(maintenant: Long = System.currentTimeMillis()): Pair<String, File> {
        val horodatage = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date(maintenant))
        val suffixe = Random.nextInt(0x1000, 0xFFFF).toString(16)
        val id = "$horodatage-$suffixe"
        return id to File(dossier, "$id.m4a")
    }

    fun ajouter(enregistrement: Enregistrement) {
        synchronized(verrou) {
            ecrire(enregistrement)
            publier(_enregistrements.value.filterNot { it.id == enregistrement.id } + enregistrement)
        }
    }

    /** Applique [modification] à l'enregistrement [id] et le sauvegarde. Retourne la nouvelle valeur. */
    fun modifier(id: String, modification: (Enregistrement) -> Enregistrement): Enregistrement? {
        synchronized(verrou) {
            val actuel = obtenir(id) ?: return null
            val nouveau = modification(actuel)
            ecrire(nouveau)
            publier(_enregistrements.value.map { if (it.id == id) nouveau else it })
            return nouveau
        }
    }

    fun supprimer(id: String) {
        synchronized(verrou) {
            val e = obtenir(id) ?: return
            fichierAudio(e).delete()
            File(dossier, "$id.json").delete()
            publier(_enregistrements.value.filterNot { it.id == id })
        }
    }

    private fun ecrire(enregistrement: Enregistrement) {
        val cible = File(dossier, "${enregistrement.id}.json")
        val temporaire = File(dossier, "${enregistrement.id}.json.tmp")
        temporaire.writeText(json.encodeToString(Enregistrement.serializer(), enregistrement))
        if (!temporaire.renameTo(cible)) {
            cible.delete()
            temporaire.renameTo(cible)
        }
    }

    private fun publier(liste: List<Enregistrement>) {
        _enregistrements.value = liste.sortedByDescending { it.creeLe }
    }
}
