package fr.mycopilot.app.braindump

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import fr.mycopilot.app.MyCopilotApp
import fr.mycopilot.app.data.db.CaptureSource
import fr.mycopilot.app.data.db.JournalKind
import fr.mycopilot.app.data.db.ListKind
import fr.mycopilot.app.data.db.NoteKind
import fr.mycopilot.app.data.db.Space
import fr.mycopilot.app.domain.BrainDump
import fr.mycopilot.app.domain.Dates
import fr.mycopilot.app.domain.DumpKind
import fr.mycopilot.app.domain.ParserContext
import fr.mycopilot.app.ui.braindump.BrainDumpActions
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Vide-tête de bout en bout sur la vraie base : dictée → éléments → rangement → annulation → priorités. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class BrainDumpFlowTest {
    private val app: MyCopilotApp = ApplicationProvider.getApplicationContext()
    private val c get() = app.container
    private val ctx = ParserContext(Dates.today())

    private suspend fun pending() = c.db.captures().observePending(CaptureSource.VIDE_TETE).first()

    @Test
    fun dictationIsSavedSortedAndUndoable() = runBlocking {
        fr.mycopilot.app.data.Seed.ensure(c.db)
        val dictation = "appeler le garage demain et puis acheter du pain et du lait j'ai peur de rater l'examen. Idée : faire un podcast. Le dossier CAF"
        val parts = BrainDumpActions.add(c, dictation)
        assertEquals(5, parts.size)
        val items = pending()
        assertEquals(parts, items.map { it.text })
        // Les éléments sont aussi visibles dans la boîte de réception : rien ne se perd.
        assertEquals(5, c.db.captures().observeInbox().first().count { it.source == CaptureSource.VIDE_TETE })

        val kinds = items.map { BrainDump.suggest(it.text, ctx).kind }
        assertEquals(listOf(DumpKind.TACHE, DumpKind.COURSES, DumpKind.SOUCI, DumpKind.IDEE, DumpKind.A_TRIER), kinds)

        // Tâche avec échéance, comme la saisie vocale des tâches
        val garage = items[0]
        val task = BrainDumpActions.classify(c, garage, DumpKind.TACHE, BrainDump.suggest(garage.text, ctx))
        val created = c.db.tasks().get(task.taskIds.single())!!
        assertEquals("Appeler le garage", created.title)
        assertEquals(Dates.todayEpoch() + 1, created.dueDate)

        // Courses : un article par produit dans la liste « Courses »
        val shopping = BrainDumpActions.classify(c, items[1], DumpKind.COURSES, null)
        val list = c.db.home().observeLists().first().first { it.kind == ListKind.COURSES }
        assertTrue(c.db.home().observeItems(list.id).first().map { it.text }.containsAll(listOf("Pain", "Lait")))

        // Souci : journal privé ; idée : notes
        BrainDumpActions.classify(c, items[2], DumpKind.SOUCI, null)
        assertTrue(
            c.db.selfControl().observeJournal(JournalKind.COACHING).first()
                .any { it.note == "J'ai peur de rater l'examen" && it.context == BrainDumpActions.SOUCI_CONTEXT },
        )
        BrainDumpActions.classify(c, items[3], DumpKind.IDEE, null)
        assertTrue(c.db.notes().observe(Space.entries).first().any { it.kind == NoteKind.IDEE && it.source == "Vide-tête" })

        // Lâcher
        val dropped = BrainDumpActions.drop(c, items[4])
        assertEquals(0, pending().size)

        // Annuler remet l'élément à trier et retire ce qui avait été créé
        task.undo()
        shopping.undo()
        dropped.undo()
        assertNull(c.db.tasks().get(created.id))
        assertEquals(0, c.db.home().observeItems(list.id).first().count { it.text == "Pain" || it.text == "Lait" })
        assertEquals(listOf("Appeler le garage demain", "Acheter du pain et du lait", "Le dossier CAF"), pending().map { it.text })

        // Priorités du jour
        val again = BrainDumpActions.classify(c, pending().first(), DumpKind.TACHE, null)
        assertEquals(1, BrainDumpActions.prioritize(c, again.taskIds))
        assertEquals(Dates.todayEpoch(), c.db.tasks().get(again.taskIds.single())!!.priorityDay)
    }

    @Test
    fun editingSplitsIntoSeveralItems() = runBlocking {
        BrainDumpActions.add(c, "rappeler Paul")
        val cap = pending().last()
        assertEquals(2, BrainDumpActions.edit(c, cap, "rappeler Paul\nenvoyer le devis"))
        assertTrue(pending().map { it.text }.containsAll(listOf("Rappeler Paul", "Envoyer le devis")))
    }

    @Test
    fun appointmentWithoutTimeOpensPrefilledAgenda() = runBlocking {
        BrainDumpActions.add(c, "rendez-vous chez le dentiste jeudi")
        val cap = pending().last()
        val s = BrainDump.suggest(cap.text, ctx)
        val o = BrainDumpActions.classify(c, cap, DumpKind.RDV, s)
        assertTrue(o.route!!.startsWith("event/0?day="))
        assertTrue(o.route!!.contains("title="))
    }
}
