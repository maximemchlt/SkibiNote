package fr.plumier.notes.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.RoomDatabase
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteQuery
import fr.plumier.notes.model.AlignKind
import fr.plumier.notes.model.DEFAULT_PAPER_COLOR
import fr.plumier.notes.model.FontKind
import fr.plumier.notes.model.LineStyle
import fr.plumier.notes.model.PageStyle
import fr.plumier.notes.model.Paper
import fr.plumier.notes.model.ToolKind
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "notes")
data class NoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val folder: String = "", // "" = pas de dossier
    val cover: Int,
    val createdAt: Long,
    val updatedAt: Long,
    @ColumnInfo(defaultValue = "0") val favorite: Boolean = false,
    @ColumnInfo(defaultValue = "") val subject: String = "",
    /** Date de mise à la corbeille ; 0 = pas à la corbeille. */
    @ColumnInfo(defaultValue = "0") val trashedAt: Long = 0,
    /** Image de couverture dans imagesDir. */
    val coverFile: String? = null,
)

/** Dossier créé à la main (même vide) ou mis en favori ; [path] = « Maths/Algèbre ». */
@Entity(tableName = "folders")
data class FolderEntity(@PrimaryKey val path: String, @ColumnInfo(defaultValue = "0") val favorite: Boolean = false)

@Entity(
    tableName = "pages",
    foreignKeys = [ForeignKey(NoteEntity::class, ["id"], ["noteId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("noteId")],
)
data class PageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val noteId: Long,
    val position: Int,
    val paper: Paper,
    @ColumnInfo(defaultValue = "$DEFAULT_PAPER_COLOR") val paperColor: Int,
    @ColumnInfo(defaultValue = "32") val spacing: Float,
    @ColumnInfo(defaultValue = "0") val margin: Float,
    @ColumnInfo(defaultValue = "1131") val h: Float,
    @ColumnInfo(defaultValue = "595") val wPt: Float,
    val bg: String?,
    @ColumnInfo(defaultValue = "-1") val bgIndex: Int,
    /** Augmente à chaque modification du contenu ou du style : l'index de recherche s'en sert. */
    @ColumnInfo(defaultValue = "1") val rev: Long = 1,
    @ColumnInfo(defaultValue = "0") val turn: Int = 0,
    @ColumnInfo(defaultValue = "0") val bookmark: Boolean = false,
    val outline: String? = null,
    /** Date de mise à la corbeille des pages ; 0 = page visible. */
    @ColumnInfo(defaultValue = "0") val trashedAt: Long = 0,
) {
    constructor(noteId: Long, position: Int, s: PageStyle) :
        this(0, noteId, position, s.paper, s.color, s.spacing, s.margin, s.h, s.wPt, s.bg, s.bgIndex, turn = s.turn)

    val style get() = PageStyle(paper, paperColor, spacing, margin, h, wPt, bg, bgIndex, turn)
}

@Entity(
    tableName = "strokes",
    foreignKeys = [ForeignKey(PageEntity::class, ["id"], ["pageId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("pageId")],
)
class StrokeEntity(
    @PrimaryKey val id: Long,
    val pageId: Long,
    val tool: ToolKind,
    val color: Int,
    val width: Float,
    val points: ByteArray,
    @ColumnInfo(defaultValue = "0") val z: Long,
    @ColumnInfo(defaultValue = "SOLID") val line: LineStyle,
    @ColumnInfo(defaultValue = "0") val shape: Boolean,
    val fill: Int?,
    val plot: String?,
    @ColumnInfo(defaultValue = "1") val dashLen: Float,
    @ColumnInfo(defaultValue = "1") val dashGap: Float,
)

@Entity(
    tableName = "images",
    foreignKeys = [ForeignKey(PageEntity::class, ["id"], ["pageId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("pageId")],
)
data class ImageEntity(
    @PrimaryKey val id: Long,
    val pageId: Long,
    val file: String,
    val x: Float,
    val y: Float,
    val w: Float,
    val h: Float,
    @ColumnInfo(defaultValue = "0") val rotation: Float,
)

@Entity(
    tableName = "texts",
    foreignKeys = [ForeignKey(PageEntity::class, ["id"], ["pageId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("pageId")],
)
data class TextEntity(
    @PrimaryKey val id: Long,
    val pageId: Long,
    val text: String,
    val x: Float,
    val y: Float,
    val w: Float,
    val size: Float,
    val color: Int,
    val font: FontKind,
    val align: AlignKind,
    val rotation: Float,
    @ColumnInfo(defaultValue = "0") val comment: Boolean,
    @ColumnInfo(defaultValue = "0") val latex: Boolean,
    @ColumnInfo(defaultValue = "0") val closed: Boolean,
)

/** Texte lu d'une page, pour la recherche. [folded] = le tout normalisé ; [inkDone] faux si l'écriture n'a pas pu être lue. */
@Entity(
    tableName = "page_text",
    foreignKeys = [ForeignKey(PageEntity::class, ["id"], ["pageId"], onDelete = ForeignKey.CASCADE)],
)
data class PageTextEntity(
    @PrimaryKey val pageId: Long,
    val rev: Long,
    val typed: String,
    val ink: String,
    val doc: String,
    val folded: String,
    val inkDone: Boolean,
)

data class PageRef(val pageId: Long, val rev: Long, val noteId: Long)
data class PageHit(
    val pageId: Long, val noteId: Long, val position: Int, val title: String, val folder: String,
    val typed: String, val ink: String, val doc: String,
)
data class NoteFolder(val id: Long, val folder: String)

/** [isPdf] : la première page a un fond PDF. */
data class NoteSummary(@Embedded val note: NoteEntity, val pageCount: Int, val isPdf: Boolean = false)

private const val SUMMARY = "SELECT n.*, (SELECT COUNT(*) FROM pages p WHERE p.noteId = n.id AND p.trashedAt = 0) AS pageCount, " +
    "COALESCE((SELECT p.bg LIKE '%.pdf' FROM pages p WHERE p.noteId = n.id AND p.trashedAt = 0 ORDER BY p.position LIMIT 1), 0) AS isPdf FROM notes n "

/** Fonctions bloquantes : les écritures passent par le fil unique de [NotesRepository], seules des lectures en sortent. */
@Dao
interface NotesDao {
    @Query(SUMMARY + "WHERE n.trashedAt = 0 ORDER BY n.updatedAt DESC")
    fun summaries(): Flow<List<NoteSummary>>
    @Query(SUMMARY + "WHERE n.trashedAt > 0 ORDER BY n.trashedAt DESC")
    fun trashed(): Flow<List<NoteSummary>>

    @Query("SELECT * FROM notes WHERE id = :id") fun note(id: Long): NoteEntity?
    @Insert fun insertNote(n: NoteEntity): Long
    @Query("UPDATE notes SET title = :title WHERE id = :id") fun rename(id: Long, title: String)
    @Query("UPDATE notes SET folder = :folder WHERE id = :id") fun move(id: Long, folder: String)
    @Query("UPDATE notes SET cover = :cover, coverFile = :coverFile WHERE id = :id") fun setCover(id: Long, cover: Int, coverFile: String?)
    @Query("UPDATE notes SET updatedAt = :now WHERE id = :id") fun touch(id: Long, now: Long)
    // Corbeille : updatedAt ne bouge pas ; la suppression définitive n'agit que sur ce qui y est vraiment.
    @Query("UPDATE notes SET trashedAt = :now WHERE id IN (:ids) AND trashedAt = 0") fun trash(ids: List<Long>, now: Long)
    @Query("UPDATE notes SET trashedAt = 0 WHERE id IN (:ids)") fun untrash(ids: List<Long>)
    @Query("DELETE FROM notes WHERE id IN (:ids) AND trashedAt > 0") fun deleteForever(ids: List<Long>)
    @Query("DELETE FROM notes WHERE trashedAt > 0") fun emptyTrash()
    @Query("SELECT coverFile FROM notes WHERE coverFile IS NOT NULL") fun coverFiles(): List<String>
    @Query("UPDATE notes SET favorite = :favorite WHERE id = :id") fun setFavorite(id: Long, favorite: Boolean)
    @Query("UPDATE notes SET subject = :subject WHERE id = :id") fun setSubject(id: Long, subject: String)
    @Query("SELECT id, folder FROM notes") fun noteFolders(): List<NoteFolder>

    @Query("SELECT * FROM folders") fun folders(): Flow<List<FolderEntity>>
    @Query("SELECT * FROM folders") fun folderList(): List<FolderEntity>
    @Insert(onConflict = OnConflictStrategy.IGNORE) fun insertFolder(f: FolderEntity)
    @Query("UPDATE folders SET favorite = 1 WHERE path = :path") fun markFavorite(path: String)
    @Query("UPDATE folders SET favorite = 1 - favorite WHERE path = :path") fun flipFavorite(path: String)
    @Query("DELETE FROM folders WHERE path = :path") fun deleteFolder(path: String)

    // Les pages à la corbeille gardent leur ligne : toute lecture de pages doit filtrer trashedAt,
    // sauf le nettoyage des fichiers orphelins qui les protège.
    @Query("SELECT * FROM pages WHERE noteId = :noteId AND trashedAt = 0 ORDER BY position") fun pages(noteId: Long): List<PageEntity>
    @Query("SELECT * FROM pages WHERE noteId = :noteId AND trashedAt = 0 ORDER BY position LIMIT 1") fun firstPage(noteId: Long): PageEntity?
    @Query("SELECT * FROM pages WHERE noteId = :noteId AND trashedAt > 0 ORDER BY trashedAt DESC, position")
    fun trashedPages(noteId: Long): List<PageEntity>
    @Query("UPDATE pages SET trashedAt = :at WHERE id = :id") fun setPageTrashedAt(id: Long, at: Long)
    @Query("DELETE FROM pages WHERE id = :id AND noteId = :noteId AND trashedAt > 0") fun deleteTrashedPage(noteId: Long, id: Long)
    @Query("UPDATE pages SET bookmark = :on WHERE id = :id AND noteId = :noteId") fun setBookmark(noteId: Long, id: Long, on: Boolean)
    @Query("UPDATE pages SET outline = :title WHERE id = :id AND noteId = :noteId") fun setOutline(noteId: Long, id: Long, title: String?)
    @Insert fun insertPage(p: PageEntity): Long
    @Query("UPDATE pages SET position = :position WHERE id = :id") fun setPosition(id: Long, position: Int)
    @Query(
        "UPDATE pages SET paper = :paper, paperColor = :color, spacing = :spacing, margin = :margin, " +
            "h = :h, wPt = :wPt, bg = :bg, bgIndex = :bgIndex, turn = :turn WHERE id = :id"
    )
    fun setStyle(id: Long, paper: Paper, color: Int, spacing: Float, margin: Float, h: Float, wPt: Float, bg: String?, bgIndex: Int, turn: Int)
    @Query("SELECT DISTINCT bg FROM pages WHERE bg IS NOT NULL") fun backgroundFiles(): List<String>
    @Query("DELETE FROM pages WHERE id = :id") fun deletePage(id: Long)
    @Query("SELECT * FROM pages WHERE id = :id") fun page(id: Long): PageEntity?
    @Query("UPDATE pages SET rev = rev + 1 WHERE id = :id") fun bumpRev(id: Long)
    @Query("UPDATE pages SET noteId = :noteId, position = :position WHERE id = :id") fun relocate(id: Long, noteId: Long, position: Int)

    // Index de recherche : aucune de ces requêtes ne touche updatedAt.
    @Query(
        "SELECT p.id AS pageId, p.rev AS rev, p.noteId AS noteId FROM pages p JOIN notes n ON n.id = p.noteId " +
            "LEFT JOIN page_text t ON t.pageId = p.id " +
            "WHERE n.trashedAt = 0 AND p.trashedAt = 0 AND (t.pageId IS NULL OR t.rev <> p.rev OR (:inkReady AND t.inkDone = 0)) " +
            "ORDER BY n.updatedAt DESC, n.id DESC, p.position"
    )
    fun stalePages(inkReady: Boolean): List<PageRef>
    @Upsert fun putPageText(t: PageTextEntity)
    @Query("SELECT COUNT(*) FROM page_text") fun pageTextCount(): Flow<Int>
    @RawQuery fun searchPages(q: SupportSQLiteQuery): List<PageHit>

    @Query("SELECT * FROM strokes WHERE pageId = :pageId ORDER BY z, id") fun strokes(pageId: Long): List<StrokeEntity>
    @Upsert fun putStrokes(s: List<StrokeEntity>)
    @Query("DELETE FROM strokes WHERE id IN (:ids)") fun deleteStrokes(ids: List<Long>)

    @Query("SELECT * FROM images WHERE pageId = :pageId ORDER BY id") fun images(pageId: Long): List<ImageEntity>
    @Upsert fun putImages(i: List<ImageEntity>)
    @Query("DELETE FROM images WHERE id IN (:ids)") fun deleteImages(ids: List<Long>)
    @Query("SELECT file FROM images") fun imageFiles(): List<String>

    // taille d'un carnet : octets des traits, puis les fichiers qu'il utilise
    @Query("SELECT COALESCE(SUM(LENGTH(s.points)), 0) FROM strokes s JOIN pages p ON p.id = s.pageId WHERE p.noteId = :noteId AND p.trashedAt = 0")
    fun strokeBytes(noteId: Long): Long
    @Query(
        "SELECT i.file FROM images i JOIN pages p ON p.id = i.pageId WHERE p.noteId = :noteId AND p.trashedAt = 0 " +
            "UNION SELECT bg FROM pages WHERE noteId = :noteId AND trashedAt = 0 AND bg IS NOT NULL " +
            "UNION SELECT coverFile FROM notes WHERE id = :noteId AND coverFile IS NOT NULL"
    )
    fun noteFiles(noteId: Long): List<String>

    @Query("SELECT * FROM texts WHERE pageId = :pageId ORDER BY id") fun texts(pageId: Long): List<TextEntity>
    @Upsert fun putTexts(t: List<TextEntity>)
    @Query("DELETE FROM texts WHERE id IN (:ids)") fun deleteTexts(ids: List<Long>)

    @Query(
        "SELECT MAX(COALESCE((SELECT MAX(id) FROM strokes), 0), COALESCE((SELECT MAX(id) FROM images), 0), " +
            "COALESCE((SELECT MAX(id) FROM texts), 0))"
    )
    fun maxItemId(): Long
}

@Database(entities = [NoteEntity::class, FolderEntity::class, PageEntity::class, StrokeEntity::class, ImageEntity::class, TextEntity::class, PageTextEntity::class], version = 10, exportSchema = false)
abstract class NotesDb : RoomDatabase() {
    abstract fun dao(): NotesDao
}

/** 0.2 vers 0.3 : zones de texte, rotation des photos, couleur du papier, ordre de dessin. */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE pages ADD COLUMN paperColor INTEGER NOT NULL DEFAULT $DEFAULT_PAPER_COLOR")
        db.execSQL("ALTER TABLE images ADD COLUMN rotation REAL NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE strokes ADD COLUMN z INTEGER NOT NULL DEFAULT 0")
        db.execSQL("UPDATE strokes SET z = id")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS texts (id INTEGER NOT NULL, pageId INTEGER NOT NULL, text TEXT NOT NULL, " +
                "x REAL NOT NULL, y REAL NOT NULL, w REAL NOT NULL, size REAL NOT NULL, color INTEGER NOT NULL, " +
                "font TEXT NOT NULL, align TEXT NOT NULL, rotation REAL NOT NULL, PRIMARY KEY(id), " +
                "FOREIGN KEY(pageId) REFERENCES pages(id) ON UPDATE NO ACTION ON DELETE CASCADE)"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS index_texts_pageId ON texts (pageId)")
    }
}

/** 0.3 vers 0.4 : format, marge, espacement et fond des pages, commentaires. */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE pages ADD COLUMN spacing REAL NOT NULL DEFAULT 32")
        db.execSQL("ALTER TABLE pages ADD COLUMN margin REAL NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE pages ADD COLUMN h REAL NOT NULL DEFAULT 1131")
        db.execSQL("ALTER TABLE pages ADD COLUMN wPt REAL NOT NULL DEFAULT 595")
        db.execSQL("ALTER TABLE pages ADD COLUMN bg TEXT")
        db.execSQL("ALTER TABLE pages ADD COLUMN bgIndex INTEGER NOT NULL DEFAULT -1")
        db.execSQL("ALTER TABLE texts ADD COLUMN comment INTEGER NOT NULL DEFAULT 0")
    }
}

/**
 * 0.4 vers 0.5 : favoris, matière, dossiers vides, révision des pages, texte lu pour la recherche.
 * Types, NOT NULL, valeurs par défaut et clé étrangère doivent être exactement ceux que Room attend.
 */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE notes ADD COLUMN favorite INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE notes ADD COLUMN subject TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE pages ADD COLUMN rev INTEGER NOT NULL DEFAULT 1")
        db.execSQL("CREATE TABLE IF NOT EXISTS folders (path TEXT NOT NULL, PRIMARY KEY(path))")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS page_text (pageId INTEGER NOT NULL, rev INTEGER NOT NULL, typed TEXT NOT NULL, " +
                "ink TEXT NOT NULL, doc TEXT NOT NULL, folded TEXT NOT NULL, inkDone INTEGER NOT NULL, PRIMARY KEY(pageId), " +
                "FOREIGN KEY(pageId) REFERENCES pages(id) ON UPDATE NO ACTION ON DELETE CASCADE)"
        )
    }
}

/** 0.7 vers 0.8 : style de ligne des traits (continu, tirets, axe). */
val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE strokes ADD COLUMN line TEXT NOT NULL DEFAULT 'SOLID'")
    }
}

/** 0.9 : zones de texte qui contiennent une formule LaTeX. */
val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE texts ADD COLUMN latex INTEGER NOT NULL DEFAULT 0")
    }
}

/** 1.0 : corbeille, image de couverture, dossiers favoris. */
val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE notes ADD COLUMN trashedAt INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE notes ADD COLUMN coverFile TEXT")
        db.execSQL("ALTER TABLE folders ADD COLUMN favorite INTEGER NOT NULL DEFAULT 0")
    }
}

/** 1.1 : pages pivotées, signets, plan, corbeille de pages, commentaires fermés, formes et leur fond. */
val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE pages ADD COLUMN turn INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE pages ADD COLUMN bookmark INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE pages ADD COLUMN outline TEXT")
        db.execSQL("ALTER TABLE pages ADD COLUMN trashedAt INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE texts ADD COLUMN closed INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE strokes ADD COLUMN shape INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE strokes ADD COLUMN fill INTEGER")
    }
}

/** 1.3 : courbes de fonctions sur les repères (JSON). */
val MIGRATION_8_9 = object : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE strokes ADD COLUMN plot TEXT")
    }
}

/** 1.6 : longueur et espacement des tirets, par trait. */
val MIGRATION_9_10 = object : Migration(9, 10) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE strokes ADD COLUMN dashLen REAL NOT NULL DEFAULT 1")
        db.execSQL("ALTER TABLE strokes ADD COLUMN dashGap REAL NOT NULL DEFAULT 1")
    }
}
