package io.github.xc3qaq.opencodefold.port

import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsProvider
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileNotFoundException
import java.nio.file.Files

class ContainerDocumentsProvider : DocumentsProvider() {
    companion object {
        private const val ROOT_ID = "linux"
        private const val ROOT_DOCUMENT_ID = "/"
        private val DEFAULT_ROOT_PROJECTION = arrayOf(
            DocumentsContract.Root.COLUMN_ROOT_ID,
            DocumentsContract.Root.COLUMN_DOCUMENT_ID,
            DocumentsContract.Root.COLUMN_TITLE,
            DocumentsContract.Root.COLUMN_SUMMARY,
            DocumentsContract.Root.COLUMN_FLAGS,
            DocumentsContract.Root.COLUMN_ICON,
        )
        private val DEFAULT_DOCUMENT_PROJECTION = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_FLAGS,
        )
    }

    private val rootDir: File by lazy { File(context!!.filesDir, "ubuntu") }
    private val docsDir: File by lazy { File(context!!.filesDir, "Documents") }

    private fun resolver() = ContainerPathResolver(
        rootDir = rootDir,
        docsDir = docsDir,
        docsVirtualPath = docsDir.path,
        sdcardDir = File("/storage/emulated/0"),
        sdcardEnabled = Environment.isExternalStorageManager(),
    )

    private fun isMountPoint(documentId: String): Boolean {
        val normalized = ContainerPathResolver.normalizeDocumentId(documentId)
        return normalized == "/" ||
            normalized == "/sdcard" ||
            normalized == ContainerPathResolver.normalizeDocumentId(docsDir.path)
    }

    override fun onCreate(): Boolean = true

    override fun queryRoots(projection: Array<out String>?): Cursor {
        val cols = projection ?: DEFAULT_ROOT_PROJECTION
        val out = MatrixCursor(cols)
        if (rootDir.isDirectory) {
            val row = out.newRow()
            for (i in cols.indices) {
                when (cols[i]) {
                    DocumentsContract.Root.COLUMN_ROOT_ID -> row.add(ROOT_ID)
                    DocumentsContract.Root.COLUMN_DOCUMENT_ID -> row.add(ROOT_DOCUMENT_ID)
                    DocumentsContract.Root.COLUMN_TITLE -> row.add(context!!.getString(ai.opencode.app.R.string.foldcode_app_name))
                    DocumentsContract.Root.COLUMN_SUMMARY -> row.add("/")
                    DocumentsContract.Root.COLUMN_FLAGS -> row.add(
                        DocumentsContract.Root.FLAG_LOCAL_ONLY or DocumentsContract.Root.FLAG_SUPPORTS_IS_CHILD
                    )
                    DocumentsContract.Root.COLUMN_ICON -> row.add(context!!.applicationInfo.icon)
                    else -> row.add(null)
                }
            }
        }
        return out
    }

    override fun queryDocument(documentId: String?, projection: Array<out String>?): Cursor {
        val cols = projection ?: DEFAULT_DOCUMENT_PROJECTION
        val out = MatrixCursor(cols)
        val docId = normalizeOrThrow(documentId)
        val resolved = resolver().resolve(docId)
        val file = resolved.file
        val name = if (docId == ROOT_DOCUMENT_ID) "/" else docId.substringAfterLast('/')
        addRow(out, docId, name, file)
        return out
    }

    override fun queryChildDocuments(
        parentDocumentId: String?,
        projection: Array<out String>?,
        sortOrder: String?,
    ): Cursor {
        val cols = projection ?: DEFAULT_DOCUMENT_PROJECTION
        val out = MatrixCursor(cols)
        val parentId = normalizeOrThrow(parentDocumentId)
        val resolved = resolver().resolve(parentId)
        if (!resolved.file.isDirectory) throw FileNotFoundException("Not a directory: $parentId")
        val children = resolved.file.listFiles().orEmpty().sortedBy { it.name }
        val r = resolver()
        for (child in children) {
            if (parentId == ROOT_DOCUMENT_ID && child.name in setOf("proc", "sys", "dev")) continue
            val childId = if (parentId == ROOT_DOCUMENT_ID) "/${child.name}" else "$parentId/${child.name}"
            try {
                val target = r.resolve(childId).file
                val isDir = target.isDirectory
                if (!isDir && !Files.isRegularFile(target.toPath())) continue
                addRow(out, childId, child.name, target)
            } catch (_: FileNotFoundException) {
            }
        }
        return out
    }

    override fun isChildDocument(parentDocumentId: String?, documentId: String?): Boolean {
        if (parentDocumentId == null || documentId == null) return false
        val parent = ContainerPathResolver.normalizeDocumentId(parentDocumentId)
        val child = ContainerPathResolver.normalizeDocumentId(documentId)
        if (parent == ROOT_DOCUMENT_ID) return child != ROOT_DOCUMENT_ID
        return child.startsWith("$parent/")
    }

    override fun getDocumentType(documentId: String?): String {
        val docId = normalizeOrThrow(documentId)
        val file = resolver().resolve(docId).file
        return if (file.isDirectory) DocumentsContract.Document.MIME_TYPE_DIR else mimeType(file.name)
    }

    override fun openDocument(documentId: String?, mode: String?, signal: CancellationSignal?): ParcelFileDescriptor {
        val docId = normalizeOrThrow(documentId)
        val file = resolver().resolve(docId).file
        val openMode = mode ?: "r"
        val canCreate = 'w' in openMode
        if (file.exists() || file.isDirectory) {
            if (!file.isFile || !Files.isRegularFile(file.toPath())) {
                throw FileNotFoundException("Not a regular file: $docId")
            }
        } else {
            if (!canCreate || file.parentFile?.isDirectory != true) {
                throw FileNotFoundException("File does not exist: $docId")
            }
        }
        signal?.throwIfCanceled()
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(openMode))
    }

    override fun createDocument(
        parentDocumentId: String?,
        mimeType: String?,
        displayName: String?,
    ): String {
        val parentId = normalizeOrThrow(parentDocumentId)
        val parent = resolver().resolve(parentId).file
        if (!parent.isDirectory) throw FileNotFoundException("Not a directory: $parentId")
        val cleanName = sanitizeName(displayName)
        val isDir = mimeType == DocumentsContract.Document.MIME_TYPE_DIR
        val dot = cleanName.lastIndexOf('.')
        val base = if (dot > 0) cleanName.substring(0, dot) else cleanName
        val ext = if (dot > 0) cleanName.substring(dot) else ""
        var target = File(parent, cleanName)
        var index = 1
        while (target.exists() || Files.isSymbolicLink(target.toPath())) {
            target = File(parent, "$base ($index)$ext")
            index++
        }
        val created = if (isDir) target.mkdir() else target.createNewFile()
        if (!created) throw FileNotFoundException("Failed to create $cleanName")
        val childVirtual = (if (parentId == ROOT_DOCUMENT_ID) "" else parentId) + "/" + target.name
        return childVirtual
    }

    override fun deleteDocument(documentId: String?) {
        val docId = normalizeOrThrow(documentId)
        if (isMountPoint(docId)) throw SecurityException("Cannot delete mount point: $docId")
        val file = resolver().resolve(docId).file
        if (!file.exists()) throw FileNotFoundException("Does not exist: $docId")
        if (!file.deleteRecursively()) throw FileNotFoundException("Failed to delete: $docId")
    }

    override fun renameDocument(documentId: String?, displayName: String?): String {
        val docId = normalizeOrThrow(documentId)
        if (isMountPoint(docId)) throw SecurityException("Cannot rename mount point: $docId")
        val file = resolver().resolve(docId).file
        val cleanName = sanitizeName(displayName)
        val parentFile = file.parentFile ?: throw FileNotFoundException("No parent for $docId")
        val target = File(parentFile, cleanName)
        if (target.exists() || Files.isSymbolicLink(target.toPath())) {
            throw FileNotFoundException("Target already exists: $cleanName")
        }
        if (!file.renameTo(target)) throw FileNotFoundException("Failed to rename $docId")
        val parentVirtual = docId.substringBeforeLast('/', "").ifEmpty { ROOT_DOCUMENT_ID }
        val newDocId = if (parentVirtual == ROOT_DOCUMENT_ID) "/$cleanName" else "$parentVirtual/$cleanName"
        return newDocId
    }

    private fun addRow(out: MatrixCursor, docId: String, name: String, file: File) {
        val isDir = file.isDirectory
        var flags = DocumentsContract.Document.FLAG_SUPPORTS_DELETE or DocumentsContract.Document.FLAG_SUPPORTS_RENAME
        if (isDir) flags = flags or DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE
        else flags = flags or DocumentsContract.Document.FLAG_SUPPORTS_WRITE
        val row = out.newRow()
        for (i in 0 until out.columnCount) {
            when (out.getColumnName(i)) {
                DocumentsContract.Document.COLUMN_DOCUMENT_ID -> row.add(docId)
                DocumentsContract.Document.COLUMN_DISPLAY_NAME -> row.add(name)
                DocumentsContract.Document.COLUMN_MIME_TYPE -> row.add(
                    if (isDir) DocumentsContract.Document.MIME_TYPE_DIR else mimeType(name)
                )
                DocumentsContract.Document.COLUMN_SIZE -> row.add(if (isDir) null else file.length())
                DocumentsContract.Document.COLUMN_LAST_MODIFIED -> row.add(file.lastModified())
                DocumentsContract.Document.COLUMN_FLAGS -> row.add(flags)
                else -> row.add(null)
            }
        }
    }

    private fun mimeType(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: if (ext == "md" || ext == "log" || ext == "conf") "text/plain" else "application/octet-stream"
    }

    private fun normalizeOrThrow(documentId: String?): String {
        if (documentId == null) throw FileNotFoundException("Missing documentId")
        return ContainerPathResolver.normalizeDocumentId(documentId)
    }

    private fun sanitizeName(raw: String?): String {
        val name = raw.orEmpty().substringAfterLast('/').substringAfterLast('\\').trim()
        if (name.isEmpty() || name == "." || name == "..") throw IllegalArgumentException("Invalid file name")
        return name
    }
}
