package app.dualdeck.hanjm.data;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.util.Log;

import java.io.File;
import java.io.IOException;

public final class VideoExportTreeReceiver extends BroadcastReceiver {
    private static final String TAG = "HanjmExportFixture";

    @Override
    public void onReceive(Context context, Intent intent) {
        try {
            String session = intent.getStringExtra("session");
            File folder = VideoExportDocumentsProvider.sessionRoot(context, session);
            Uri rootTree = DocumentsContract.buildTreeDocumentUri(
                VideoExportDocumentsProvider.AUTHORITY, "root");
            Uri sessionTree = DocumentsContract.buildTreeDocumentUri(
                VideoExportDocumentsProvider.AUTHORITY, "Hanjm/" + session);
            int permissions = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
            if (intent.getBooleanExtra("cleanup", false)
                || intent.getBooleanExtra("revokeOnly", false)) {
                context.revokeUriPermission(rootTree, permissions);
                context.revokeUriPermission(sessionTree, permissions);
                if (intent.getBooleanExtra("cleanup", false)) delete(folder);
            } else {
                if (!intent.getBooleanExtra("grantOnly", false) && !folder.mkdirs()) {
                    throw new IOException("Cannot create export-test session");
                }
                if (intent.getBooleanExtra("rejectRename", false)
                    && !new File(folder, VideoExportDocumentsProvider.REJECT_RENAME_FILE).createNewFile()) {
                    throw new IOException("Cannot configure export-test rename rejection");
                }
                if (intent.getBooleanExtra("rejectDelete", false)
                    && !new File(folder, VideoExportDocumentsProvider.REJECT_DELETE_FILE).createNewFile()) {
                    throw new IOException("Cannot configure export-test delete rejection");
                }
                String target = intent.getStringExtra("targetPackage");
                if (target == null) throw new IllegalArgumentException("Missing targetPackage");
                int grantFlags = permissions
                    | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
                    | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION;
                context.grantUriPermission(target, rootTree, grantFlags);
                context.grantUriPermission(target, sessionTree, grantFlags);
            }
            setResultCode(Activity.RESULT_OK);
            setResultData(rootTree.toString());
            Log.i(TAG, "Completed tree command for " + session);
        } catch (Exception error) {
            Log.e(TAG, "Test tree command failed", error);
            setResultCode(Activity.RESULT_CANCELED);
            setResultData(error.toString());
        }
    }

    private static void delete(File file) throws IOException {
        if (!file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) delete(child);
        }
        if (!file.delete()) throw new IOException("Cannot remove export-test document " + file);
    }
}
