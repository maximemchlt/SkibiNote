package fr.plumier.notes.ai

enum class AiError { NO_KEY, BAD_KEY, NO_CREDIT, RATE, QUOTA, OFFLINE, TOO_LARGE, REFUSED, CUT, OVERLOADED, TIMEOUT, MODEL, BAD_REQUEST, SERVER }

/**
 * Sans message : ni clé ni contenu de page ne doivent pouvoir se retrouver dans un journal.
 * [detail] : état HTTP et code Google filtré, voir [Gemini.detail].
 */
class AiException(val kind: AiError, val detail: String? = null, val transient: Boolean = false, val partial: Boolean = false) : Exception()

/** [ref] : numéro court cité par le modèle ; [note] : titre du carnet ; [number] : numéro de la page (depuis 1). */
class AiPage(val ref: Int, val note: String, val number: Int, val text: String, val jpeg: ByteArray?)

class Turn(val user: Boolean, val text: String)
