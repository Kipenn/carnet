package io.github.kipenn.carnet

import android.app.Activity
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.EditText
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject

/**
 * Petite fenêtre ouverte depuis le widget, par-dessus l'écran d'accueil.
 *  - MODE_START  : livre ou sujet, page de début, puis le chrono démarre
 *  - MODE_FINISH : page de fin, note, visibilité, puis la session est publiée
 */
class SessionDialogActivity : Activity() {

    private data class Subject(val key: String, val label: String, val group: String)
    private data class Book(val title: String, val author: String, val subject: String, val page: Int, val total: Int)

    private lateinit var subjects: List<Subject>
    private var books: List<Book> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_session)
        val w = (resources.displayMetrics.widthPixels * 0.94).toInt().coerceAtMost(dp(480))
        window.setLayout(w, ViewGroup.LayoutParams.WRAP_CONTENT)
        readData()

        val mode = intent.getStringExtra(EXTRA_MODE) ?: MODE_START
        if (mode == MODE_FINISH) setupFinish() else setupStart(intent.getStringExtra(EXTRA_KIND) ?: "lecture")
    }

    private fun readData() {
        val d = SessionStore.data(this)
        val subs = d.optJSONArray("subjects")
        subjects = if (subs != null && subs.length() > 0)
            (0 until subs.length()).map { subs.getJSONObject(it) }
                .map { Subject(it.optString("key"), it.optString("label"), it.optString("group")) }
        else listOf(
            Subject("roman", "Roman", "lecture"), Subject("essai", "Essai", "lecture"),
            Subject("maths", "Mathématiques", "etude"), Subject("autre", "Autre", "none")
        )
        val bs = d.optJSONArray("books")
        if (bs != null) books = (0 until bs.length()).map { bs.getJSONObject(it) }.map {
            Book(it.optString("title"), it.optString("author"), it.optString("subject"), it.optInt("page"), it.optInt("total"))
        }
    }

    private fun subjectsFor(kind: String) = subjects.filter {
        it.group == "both" || it.group == "none" || it.group == (if (kind == "lecture") "lecture" else "etude")
    }.sortedBy { it.group == "none" }

    /* ---------- Démarrer ---------- */

    private fun setupStart(kind: String) {
        if (SessionStore.get(this) != null) { setupFinish(); return }
        val lect = kind == "lecture"
        find<View>(R.id.d_finish).visibility = View.GONE
        find<TextView>(R.id.d_title).text = if (lect) "Session de lecture" else "Session d'étude"
        find<TextView>(R.id.d_sub).text = "Le chrono démarre dès que tu valides"
        find<TextView>(R.id.l_what).text = if (lect) "Livre" else "Ce que tu travailles"
        find<TextView>(R.id.l_subject).text = if (lect) "Genre" else "Matière"
        find<View>(R.id.l_start).visibility = if (lect) View.VISIBLE else View.GONE
        find<View>(R.id.f_start).visibility = if (lect) View.VISIBLE else View.GONE

        val list = subjectsFor(kind)
        val spinner = find<Spinner>(R.id.f_subject)
        spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, list.map { it.label })
        fun selectSubject(key: String) {
            val i = list.indexOfFirst { it.key == key }
            if (i >= 0) spinner.setSelection(i)
        }

        val what = find<AutoCompleteTextView>(R.id.f_what)
        val start = find<EditText>(R.id.f_start)
        if (lect) {
            what.hint = "Titre, ou choisis dans ta bibliothèque"
            what.setAdapter(ArrayAdapter(this, android.R.layout.simple_dropdown_item_1line, books.map { it.title }))
            // Un livre de la bibliothèque : on reprend son genre et la page atteinte
            fun fill(b: Book) { selectSubject(b.subject); start.setText(b.page.toString()) }
            books.firstOrNull()?.let { what.setText(it.title); fill(it) }
            what.addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(e: Editable?) { bookNamed(e.toString())?.let { fill(it) } }
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            })
        } else {
            what.hint = "Chapitre, notion, exercice"
        }

        // Durée : libre, ou compte à rebours qui arrête la session tout seul
        val targets = listOf(0 to "Libre", 15 to "15 min", 25 to "25 min", 45 to "45 min", 60 to "1 h", 90 to "1 h 30", 120 to "2 h")
        val targetSpinner = find<Spinner>(R.id.f_target)
        targetSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, targets.map { it.second })

        // Blocage : proposé seulement si des applis sont choisies et les autorisations données
        val focus = find<Switch>(R.id.f_focus)
        val focusReady = FocusState.blocked(this).isNotEmpty() && FocusState.usageGranted(this) && FocusState.overlayGranted(this)
        focus.visibility = if (focusReady) View.VISIBLE else View.GONE
        focus.isChecked = focusReady

        button(R.id.d_secondary, "Annuler") { finish() }
        button(R.id.d_primary, "Démarrer") {
            val title = what.text.toString().trim()
            if (title.isEmpty()) return@button error(if (lect) "Indique le livre" else "Indique ce que tu travailles")
            val page = start.text.toString().toIntOrNull()
            if (lect && page == null) return@button error("Indique la page de début")
            val subject = list.getOrNull(spinner.selectedItemPosition)?.key ?: "autre"
            val target = targets[targetSpinner.selectedItemPosition.coerceAtLeast(0)].first
            SessionStore.start(this, kind, subject, title, bookNamed(title)?.author ?: "", if (lect) page else null,
                target, focusReady && focus.isChecked)
            toast(if (target > 0) "Session lancée pour ${targets.first { it.first == target }.second}" else "Session lancée")
            finish()
        }
    }

    private fun bookNamed(t: String) = books.firstOrNull { it.title.equals(t.trim(), ignoreCase = true) }

    /* ---------- Terminer et publier ---------- */

    private fun setupFinish() {
        if (SessionStore.get(this) == null) { finish(); return }
        SessionStore.stop(this) // le temps s'arrête pendant qu'on remplit
        val s = SessionStore.get(this)!!
        val lect = s.optString("kind") == "lecture"
        val startPage = if (s.isNull("startPage")) null else s.optInt("startPage")
        val elapsed = SessionStore.elapsedMs(s)
        val title = s.optString("title")

        find<View>(R.id.d_start).visibility = View.GONE
        find<TextView>(R.id.d_title).text = "Terminer la session"
        find<TextView>(R.id.d_sub).text = listOf(title.ifBlank { SessionStore.subjectLabel(this, s.optString("subject")) },
            SessionStore.fmtDur(elapsed)).joinToString(" · ")
        listOf(R.id.l_end, R.id.f_end, R.id.d_pages).forEach { find<View>(it).visibility = if (lect) View.VISIBLE else View.GONE }
        val minutesField = find<EditText>(R.id.f_minutes)
        minutesField.setText(maxOf(1, Math.round(elapsed / 60000.0).toInt()).toString())
        val priv = find<Switch>(R.id.f_private)
        priv.isChecked = SessionStore.data(this).optString("defaultVis") == "private"

        val end = find<EditText>(R.id.f_end)
        val pagesOut = find<TextView>(R.id.d_pages)
        // Pages lues = page de fin − page de début
        fun pages(): Int? {
            val e = end.text.toString().toIntOrNull() ?: return null
            return if (startPage != null && e >= startPage) e - startPage else null
        }
        pagesOut.text = if (startPage != null) "Reprise page $startPage" else ""
        end.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(e: Editable?) {
                val p = pages()
                pagesOut.text = when {
                    p != null -> "$p page${if (p > 1) "s" else ""} lue${if (p > 1) "s" else ""}"
                    end.text.isNotEmpty() && startPage != null -> "La page de fin doit être après la page $startPage"
                    else -> if (startPage != null) "Reprise page $startPage" else ""
                }
            }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })

        button(R.id.d_secondary, "Reprendre") {
            SessionStore.resume(this)
            toast("Session reprise")
            finish()
        }
        button(R.id.d_primary, "Publier") {
            var endPage: Int? = null
            var pageCount: Int? = null
            if (lect) {
                endPage = end.text.toString().toIntOrNull() ?: return@button error("Indique la page de fin")
                if (startPage != null && endPage < startPage) return@button error("La page de fin doit être après la page de début")
                pageCount = if (startPage != null) endPage - startPage else null
            }
            // Temps réalisé : proposé d'après le chrono, modifiable
            val minutes = minutesField.text.toString().toIntOrNull()
            if (minutes == null || minutes < 1) return@button error("Indique le temps réalisé, en minutes")
            val now = System.currentTimeMillis()
            val session = JSONObject()
                .put("id", "m$now").put("user", "me")
                .put("kind", s.optString("kind")).put("subject", s.optString("subject"))
                .put("title", title).put("author", s.optString("author"))
                .put("startPage", startPage ?: JSONObject.NULL)
                .put("endPage", endPage ?: JSONObject.NULL)
                .put("pages", if (pageCount != null && pageCount > 0) pageCount else JSONObject.NULL)
                .put("minutes", minutes).put("at", now).put("bravos", 0).put("comments", 0)
                .put("note", find<EditText>(R.id.f_note).text.toString().trim())
                .put("visibility", if (priv.isChecked) "private" else "public")
            SessionStore.addPending(this, session)
            SessionStore.set(this, null)
            val dur = SessionStore.fmtDur(minutes * 60_000L)
            toast(if (priv.isChecked) "Session enregistrée en privé · $dur" else "Session publiée · $dur")
            finish()
        }
    }

    /* ---------- Petits outils ---------- */

    private fun <T : View> find(id: Int): T = findViewById(id)
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(msg: String) = Toast.makeText(applicationContext, msg, Toast.LENGTH_SHORT).show()

    private fun button(id: Int, label: String, action: () -> Unit) {
        find<TextView>(id).apply { text = label; setOnClickListener { action() } }
    }

    private fun error(msg: String) {
        find<TextView>(R.id.d_error).apply { text = msg; visibility = View.VISIBLE }
    }

    companion object {
        const val EXTRA_MODE = "mode"
        const val EXTRA_KIND = "kind"
        const val MODE_START = "start"
        const val MODE_FINISH = "finish"
    }
}
