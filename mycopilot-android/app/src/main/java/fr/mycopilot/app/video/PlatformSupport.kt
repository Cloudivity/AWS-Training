package fr.mycopilot.app.video

/**
 * Sites de formation proposés à la création (VID-01 : Maarek, Neal Davis, Cantrill, Whizlabs, Cloud Guru, AWS).
 * Les adresses sont des valeurs initiales, modifiables : seul l'utilisateur décide des domaines autorisés.
 */
data class PlatformPreset(
    val key: String,
    val name: String,
    val homeUrl: String,
    val loginUrl: String,
    val hosts: List<String>,
    val collection: String,
    val hint: String,
)

object PlatformPresets {
    val ALL = listOf(
        PlatformPreset(
            "udemy", "Udemy (Stéphane Maarek, Neal Davis…)",
            "https://www.udemy.com/home/my-courses/learning/", "https://www.udemy.com/join/login-popup/",
            listOf("udemy.com"), "Maarek",
            "Udemy peut demander un code envoyé par e-mail : il se saisit manuellement dans la page.",
        ),
        PlatformPreset(
            "cantrill", "Adrian Cantrill (learn.cantrill.io)",
            "https://learn.cantrill.io/courses/enrolled", "https://learn.cantrill.io/sign_in",
            listOf("learn.cantrill.io", "sso.teachable.com"), "Cantrill",
            "La connexion passe par la page d'identification Teachable (sso.teachable.com).",
        ),
        PlatformPreset(
            "dct", "Digital Cloud Training (Neal Davis)",
            "https://learn.digitalcloud.training/", "https://learn.digitalcloud.training/",
            listOf("digitalcloud.training"), "Neal Davis",
            "Vérifiez l'adresse de votre espace de formation et ajustez-la au besoin.",
        ),
        PlatformPreset(
            "whizlabs", "Whizlabs",
            "https://www.whizlabs.com/learn/", "https://www.whizlabs.com/learn/login",
            listOf("whizlabs.com"), "Whizlabs",
            "Les laboratoires interactifs s'ouvrent dans la même fenêtre intégrée.",
        ),
        PlatformPreset(
            "pluralsight", "A Cloud Guru / Pluralsight",
            "https://app.pluralsight.com/library/", "https://app.pluralsight.com/id",
            listOf("pluralsight.com", "acloud.guru", "acloudguru.com"), "Cloud Guru",
            "Les contenus A Cloud Guru sont désormais servis par Pluralsight.",
        ),
        PlatformPreset(
            "skillbuilder", "AWS Skill Builder",
            "https://skillbuilder.aws/", "https://skillbuilder.aws/",
            listOf("skillbuilder.aws", "signin.aws", "profile.aws.amazon.com"), "AWS",
            "Connexion par AWS Builder ID ; le code MFA éventuel se saisit manuellement.",
        ),
        PlatformPreset(
            "tutorialsdojo", "Tutorials Dojo (examens blancs)",
            "https://portal.tutorialsdojo.com/", "https://portal.tutorialsdojo.com/login/",
            listOf("tutorialsdojo.com"), "AWS",
            "Examens blancs et fiches ; aucun questionnaire n'est copié dans l'application.",
        ),
    )

    val COLLECTIONS = listOf("Maarek", "Neal Davis", "Cantrill", "Whizlabs", "Cloud Guru", "AWS", "Reading", "Labs", "IA")

    fun byKey(key: String?) = ALL.firstOrNull { it.key == key }
}

/** Fragments JavaScript injectés dans la vue web intégrée. Aucun ne stocke les secrets dans la page. */
object AutofillScripts {

    /** Encode une chaîne en littéral JavaScript sûr (guillemets, retours, balises, séparateurs Unicode). */
    fun jsString(s: String): String {
        val sb = StringBuilder("\"")
        for (c in s) {
            when (c) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\'' -> sb.append("\\'")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '<' -> sb.append("\\u003c")
                '>' -> sb.append("\\u003e")
                '&' -> sb.append("\\u0026")
                ' ' -> sb.append("\\u2028")
                ' ' -> sb.append("\\u2029")
                else -> if (c < ' ') sb.append("\\u%04x".format(c.code)) else sb.append(c)
            }
        }
        return sb.append('"').toString()
    }

    private const val HELPERS = """
function vis(e){if(!e)return false;var r=e.getBoundingClientRect();if(r.width<=0||r.height<=0)return false;var st=window.getComputedStyle(e);return st.visibility!=='hidden'&&st.display!=='none'&&!e.disabled&&!e.readOnly;}
function inputs(){return [].slice.call(document.querySelectorAll('input')).filter(vis);}
function passField(all){var pw=all.filter(function(e){return (e.type||'').toLowerCase()==='password';});var cur=pw.filter(function(e){return (e.autocomplete||'').toLowerCase()!=='new-password';});if(pw.length>1&&cur.length!==1)return {multi:true};return {field:cur[0]||null};}
function userField(all,pass){var cand=all.filter(function(e){var t=(e.type||'text').toLowerCase();return t==='email'||t==='text'||t==='tel';});var re=/user|login|email|mail|ident|account|compte|courriel/i;var bad=/search|recherche|query|coupon|promo|newsletter/i;cand=cand.filter(function(e){return !bad.test((e.name||'')+' '+(e.id||'')+' '+(e.placeholder||''));});
for(var i=0;i<cand.length;i++){var e=cand[i];var ac=(e.autocomplete||'').toLowerCase();if(ac.indexOf('username')>=0||ac.indexOf('email')>=0||(e.type||'').toLowerCase()==='email')return e;}
for(var i=0;i<cand.length;i++){var e=cand[i];if(re.test(e.name||'')||re.test(e.id||'')||re.test(e.placeholder||'')||re.test(e.getAttribute('aria-label')||''))return e;}
if(pass){var scope=pass.form?[].slice.call(pass.form.querySelectorAll('input')).filter(vis):all;var idx=scope.indexOf(pass);for(var j=idx-1;j>=0;j--){var t=(scope[j].type||'text').toLowerCase();if(t==='text'||t==='email'||t==='tel')return scope[j];}}
return null;}
"""

    /** Détecte un formulaire de connexion sans rien remplir. */
    val DETECT: String = """
(function(){try{$HELPERS
var all=inputs();var pf=passField(all);var pass=pf.field||null;var user=userField(all,pass);
return JSON.stringify({pass:!!pass,user:!!user,multi:!!pf.multi});}catch(e){return JSON.stringify({error:String(e)});}})()
""".trimIndent()

    /**
     * Remplit identifiant et mot de passe (événements « input » et « change » pour les applications React/Vue),
     * puis, si demandé, clique sur le bouton de connexion. Les formulaires d'inscription ou de changement
     * de mot de passe (plusieurs champs « mot de passe ») sont ignorés.
     */
    fun fill(username: String, password: String, submit: Boolean, allowUserOnly: Boolean): String = """
(function(u,p,s,uo){try{$HELPERS
function setv(e,v){var d=Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value');e.focus();d.set.call(e,v);e.dispatchEvent(new Event('input',{bubbles:true}));e.dispatchEvent(new Event('change',{bubbles:true}));}
var all=inputs();var pf=passField(all);if(pf.multi)return JSON.stringify({user:false,pass:false,skipped:'multi'});
var pass=pf.field||null;var user=userField(all,pass);var res={user:false,pass:false,submitted:false};
if(!pass&&!uo)user=null;
if(user&&u){if(user.value!==u)setv(user,u);res.user=true;}
if(pass&&p){setv(pass,p);res.pass=true;}
if(s&&(res.pass||(res.user&&!pass))){var f=(pass||user).form;var btn=f?f.querySelector('button[type=submit],input[type=submit]'):null;
if(!btn){var bs=[].slice.call(document.querySelectorAll('button,input[type=submit],[role=button]')).filter(vis);var bre=/^(se connecter|connexion|me connecter|connecter|log ?in|sign ?in|continuer|continue|next|suivant|valider)$/i;for(var k=0;k<bs.length;k++){var tx=(bs[k].innerText||bs[k].value||'').trim();if(bre.test(tx)){btn=bs[k];break;}}}
if(btn){setTimeout(function(){btn.click();},350);res.submitted=true;}}
return JSON.stringify(res);}catch(e){return JSON.stringify({error:String(e)});}})(${jsString(username)},${jsString(password)},$submit,$allowUserOnly)
""".trimIndent()

    /** Position de lecture d'une vidéo HTML5 de la page principale, si elle est accessible (repère VID-04). */
    val VIDEO_POSITION: String = """
(function(){try{var v=document.querySelector('video');if(!v)return '';return JSON.stringify({t:v.currentTime||0,d:isFinite(v.duration)?v.duration:0});}catch(e){return '';}})()
""".trimIndent()

    /** Adresse de type page de connexion (pour autoriser le remplissage de l'identifiant seul, en plusieurs étapes). */
    fun looksLikeLoginUrl(url: String?): Boolean {
        val u = url?.lowercase() ?: return false
        return Regex("login|log-in|signin|sign-in|sign_in|connexion|identity|/id(/|\\?|$)|auth|account/|sso\\.").containsMatchIn(u)
    }
}
