package fr.mycopilot.app

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon

/**
 * Raccourcis de l'icône de l'application (appui long) : vide-tête, capture et mode brouillard.
 * Publiés dynamiquement pour fonctionner quel que soit l'identifiant (variante debug comprise).
 */
object Shortcuts {
    fun publish(ctx: Context) {
        runCatching {
            val manager = ctx.getSystemService(ShortcutManager::class.java) ?: return
            fun shortcut(id: String, short: String, long: String, icon: Int, action: String) =
                ShortcutInfo.Builder(ctx, id)
                    .setShortLabel(short)
                    .setLongLabel(long)
                    .setIcon(Icon.createWithResource(ctx, icon))
                    .setIntent(Intent(ctx, MainActivity::class.java).setAction(action).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP))
                    .build()
            manager.setDynamicShortcuts(listOf(
                shortcut("braindump", "Vider ma tête", "Vide-tête : dicter tout ce qui encombre", R.drawable.ic_shortcut_braindump, MainActivity.ACTION_BRAINDUMP),
                shortcut("capture", "Capturer", "Capture rapide", R.drawable.ic_shortcut_capture, MainActivity.ACTION_WIDGET_CAPTURE),
                shortcut("fog", "Une chose à la fois", "Mode brouillard : une seule chose à la fois", R.drawable.ic_shortcut_fog, MainActivity.ACTION_FOG),
            ))
        }
    }

    /** Signale l'usage d'un raccourci pour que le lanceur le mette en avant. */
    fun reportUsed(ctx: Context, id: String) {
        runCatching { ctx.getSystemService(ShortcutManager::class.java)?.reportShortcutUsed(id) }
    }
}
