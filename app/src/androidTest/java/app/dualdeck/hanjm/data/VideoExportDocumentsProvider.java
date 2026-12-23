package app.dualdeck.hanjm.data;

import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract.Document;
import android.provider.DocumentsContract.Root;
import android.provider.DocumentsProvider;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Comparator;

// Manifest components must also run when the test APK starts without instrumentation.
public final class VideoExportDocumentsProvider extends DocumentsProvider {
    static final String AUTHORITY = "app.dualdeck.hanjm.test.videoexport";
    static final String TRACE_FILE = ".test-operations";
    static final String REJECT_RENAME_FILE = ".test-reject-rename";
    static final String REJECT_DELETE_FILE = ".test-reject-delete";
    private static final String ROOT_ID = "root";
    private static final String TRACE_COLUMN = "test_operations";
    private static final String[] DOCUMENT_COLUMNS = {
        Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
        Document.COLUMN_FLAGS, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED
    };

    static File exportTestRoot(Context context) {
        return new File(context.getFilesDir(), "video-export-trees");
    }

    static File sessionRoot(Context context, String session) {
        if (session == null || !session.matches("session-[a-f0-9-]{36}")) {
            throw new IllegalArgumentException(
                "Invalid export-test session segment '" + session + "'");
        }
        return new File(new File(exportTestRoot(context), "Hanjm"), session);
    }

    @Override
    public boolean onCreate() {
        File root = exportTestRoot(getContext());
        return root.mkdirs() || root.isDirectory();
    }

    private File file(String documentId) {
        try {
            File root = exportTestRoot(getContext()).getCanonicalFile();
            File result = ROOT_ID.equals(documentId) ? root
                : new File(root, documentId).getCanonicalFile();
            if (!result.equals(root) && !result.getPath().startsWith(root.getPath() + File.separator)) {
                throw new IllegalArgumentException("Document outside export-test root");
            }
            return result;
        } catch (IOException error) {
            throw new IllegalStateException(error);
        }
    }

    private String id(File value) {
        try {
            java.nio.file.Path root = exportTestRoot(getContext()).getCanonicalFile().toPath();
            java.nio.file.Path canonical = value.getCanonicalFile().toPath();
            String relative = root.relativize(canonical).toString()
                .replace(File.separatorChar, '/');
            return relative.isEmpty() ? ROOT_ID : relative;
        } catch (IOException error) {
            throw new IllegalStateException(error);
        }
    }

    private void trace(String documentId, String event) {
        String session = sessionFromDocumentId(documentId, false);
        File target = session == null
            ? new File(exportTestRoot(getContext()), TRACE_FILE)
            : new File(sessionRoot(getContext(), session), TRACE_FILE);
        try (FileOutputStream output = new FileOutputStream(target, true)) {
            output.write((event + "\n").getBytes(StandardCharsets.UTF_8));
        } catch (IOException error) {
            throw new IllegalStateException(error);
        }
    }

    private String sessionFromDocumentId(String documentId, boolean required) {
        if (documentId == null || ROOT_ID.equals(documentId)) {
            if (required) {
                throw new IllegalArgumentException(
                    "Invalid export-test document id segment '" + documentId + "'");
            }
            return null;
        }
        String[] segments = documentId.split("/");
        if (segments.length >= 2 && "Hanjm".equals(segments[0])) {
            String session = segments[1];
            if (session.matches("session-[a-f0-9-]{36}")) return session;
            if (required) {
                throw new IllegalArgumentException(
                    "Invalid export-test session segment '" + session
                        + "' in document id '" + documentId + "'");
            }
            return null;
        }
        if (required) {
            throw new IllegalArgumentException(
                "Invalid export-test document id segment '" + documentId
                    + "'; expected Hanjm/<session>/...");
        }
        return null;
    }

    @Override
    public Cursor queryRoots(String[] projection) {
        MatrixCursor cursor = new MatrixCursor(projection != null ? projection : new String[] {
            Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_TITLE, Root.COLUMN_FLAGS
        });
        MatrixCursor.RowBuilder row = cursor.newRow();
        for (String name : cursor.getColumnNames()) {
            Object value = null;
            if (Root.COLUMN_ROOT_ID.equals(name) || Root.COLUMN_DOCUMENT_ID.equals(name)) {
                value = ROOT_ID;
            } else if (Root.COLUMN_TITLE.equals(name)) {
                value = "Hanjm export test";
            } else if (Root.COLUMN_FLAGS.equals(name)) {
                value = Root.FLAG_SUPPORTS_CREATE | Root.FLAG_SUPPORTS_IS_CHILD;
            }
            row.add(name, value);
        }
        return cursor;
    }

    private void row(MatrixCursor cursor, String documentId) throws FileNotFoundException {
        File file = file(documentId);
        if (!file.exists()) throw new FileNotFoundException(documentId);
        MatrixCursor.RowBuilder row = cursor.newRow();
        for (String name : cursor.getColumnNames()) {
            Object value = null;
            if (Document.COLUMN_DOCUMENT_ID.equals(name)) value = documentId;
            else if (Document.COLUMN_DISPLAY_NAME.equals(name)) value = file.getName();
            else if (Document.COLUMN_MIME_TYPE.equals(name)) {
                value = file.isDirectory() ? Document.MIME_TYPE_DIR : "video/mp4";
            } else if (Document.COLUMN_FLAGS.equals(name)) {
                value = file.isDirectory() ? Document.FLAG_DIR_SUPPORTS_CREATE
                    : Document.FLAG_SUPPORTS_WRITE | Document.FLAG_SUPPORTS_DELETE | Document.FLAG_SUPPORTS_RENAME;
            } else if (Document.COLUMN_SIZE.equals(name)) value = file.length();
            else if (Document.COLUMN_LAST_MODIFIED.equals(name)) value = file.lastModified();
            else if (TRACE_COLUMN.equals(name)) {
                File trace = new File(file, TRACE_FILE);
                try {
                    value = trace.isFile()
                        ? new String(Files.readAllBytes(trace.toPath()), StandardCharsets.UTF_8) : "";
                } catch (IOException error) {
                    throw new IllegalStateException(error);
                }
            }
            row.add(name, value);
        }
    }

    @Override
    public Cursor queryDocument(String documentId, String[] projection) throws FileNotFoundException {
        MatrixCursor cursor = new MatrixCursor(projection != null ? projection : DOCUMENT_COLUMNS);
        row(cursor, documentId);
        return cursor;
    }

    @Override
    public Cursor queryChildDocuments(String parentDocumentId, String[] projection, String sortOrder)
        throws FileNotFoundException {
        MatrixCursor cursor = new MatrixCursor(projection != null ? projection : DOCUMENT_COLUMNS);
        File[] children = file(parentDocumentId).listFiles();
        if (children == null) return cursor;
        Arrays.sort(children, Comparator.comparing(File::getName));
        for (File child : children) {
            if (!TRACE_FILE.equals(child.getName()) && !REJECT_RENAME_FILE.equals(child.getName())) {
                row(cursor, id(child));
            }
        }
        return cursor;
    }

    @Override
    public boolean isChildDocument(String parentDocumentId, String documentId) {
        File parent = file(parentDocumentId);
        File child = file(documentId);
        return child.equals(parent)
            || child.getPath().startsWith(parent.getPath() + File.separator);
    }

    private static void validateName(String displayName) {
        if (displayName == null || displayName.trim().isEmpty() || ".".equals(displayName)
            || "..".equals(displayName) || displayName.contains("/") || displayName.contains("\\")) {
            throw new IllegalArgumentException("Invalid export-test document name");
        }
    }

    @Override
    public String createDocument(String parentDocumentId, String mimeType, String displayName)
        throws FileNotFoundException {
        validateName(displayName);
        File target = new File(file(parentDocumentId), displayName);
        try {
            boolean created = Document.MIME_TYPE_DIR.equals(mimeType) ? target.mkdir() : target.createNewFile();
            if (!created) throw new FileNotFoundException("Cannot create " + target);
        } catch (IOException error) {
            throw new FileNotFoundException(error.toString());
        }
        String id = id(target);
        trace(id, "create:" + id);
        return id;
    }

    @Override
    public ParcelFileDescriptor openDocument(String documentId, String mode, CancellationSignal signal)
        throws FileNotFoundException {
        trace(documentId, "open:" + documentId + ":" + mode);
        return ParcelFileDescriptor.open(file(documentId), ParcelFileDescriptor.parseMode(mode));
    }

    @Override
    public String renameDocument(String documentId, String displayName) throws FileNotFoundException {
        validateName(displayName);
        File source = file(documentId);
        trace(documentId, "rename-attempt:" + documentId + ":" + displayName + ":" + source.length());
        File session = sessionRoot(getContext(), sessionFromDocumentId(documentId, true));
        if (new File(session, REJECT_RENAME_FILE).exists()) {
            throw new FileNotFoundException("Synthetic rename failure");
        }
        File target = new File(source.getParentFile(), displayName);
        if (!source.renameTo(target)) throw new FileNotFoundException("Cannot rename " + documentId);
        String targetId = id(target);
        trace(targetId, "rename:" + documentId + "->" + targetId + ":" + target.length());
        return targetId;
    }

    @Override
    public void deleteDocument(String documentId) throws FileNotFoundException {
        trace(documentId, "delete:" + documentId);
        File session = sessionRoot(getContext(), sessionFromDocumentId(documentId, true));
        // The sentinel itself must remain removable so a test can turn the
        // synthetic failure off and verify the retry path.
        if (!documentId.endsWith("/" + REJECT_DELETE_FILE)
            && new File(session, REJECT_DELETE_FILE).exists()) {
            throw new FileNotFoundException("Synthetic delete failure");
        }
        if (!file(documentId).delete()) throw new FileNotFoundException("Cannot delete " + documentId);
    }
}
