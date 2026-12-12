// Copyright 2017 Archos SA
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//      http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

package com.archos.mediacenter.video.browser;

import static com.archos.filecorelibrary.FileUtils.isLocal;

import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.os.Handler;
import android.os.Looper;

import com.archos.filecorelibrary.AuthenticationException;
import com.archos.environment.ArchosUtils;
import com.archos.filecorelibrary.FileEditor;
import com.archos.filecorelibrary.FileEditorFactory;
import com.archos.filecorelibrary.FileUtilsQ;
import com.archos.filecorelibrary.MetaFile2;
import com.archos.filecorelibrary.RawLister;
import com.archos.filecorelibrary.FileUtils;
import com.archos.filecorelibrary.localstorage.ExternalSDFileWriter;
import com.archos.filecorelibrary.localstorage.LocalStorageFileEditor;
import com.archos.mediacenter.filecoreextension.UriUtils;
import com.archos.mediacenter.filecoreextension.upnp2.MetaFileFactoryWithUpnp;
import com.archos.mediacenter.filecoreextension.upnp2.RawListerFactoryWithUpnp;
import com.archos.mediacenter.utils.videodb.XmlDb;
import com.archos.mediacenter.video.browser.adapters.mappers.SeasonCursorMapper;
import com.archos.mediacenter.video.browser.adapters.mappers.VideoCursorMapper;
import com.archos.mediacenter.video.browser.adapters.object.Episode;
import com.archos.mediacenter.video.browser.adapters.object.Season;
import com.archos.mediacenter.video.browser.adapters.object.Video;
import com.archos.mediacenter.video.browser.loader.EpisodesLoader;
import com.archos.mediacenter.video.browser.loader.SeasonsLoader;
import com.archos.mediacenter.video.browser.subtitlesmanager.SubtitleManager;
import com.archos.mediacenter.video.info.SingleVideoLoader;
import com.archos.mediacenter.video.utils.VideoUtils;
import com.archos.mediaprovider.NetworkScanner;
import com.archos.mediascraper.EpisodeTags;
import com.archos.mediascraper.NfoParser;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.SftpException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Created by vapillon on 21/05/15.
 */
public class Delete {

    private static final Logger log = LoggerFactory.getLogger(Delete.class);

    public static final int OP_SINGLE_FILE = 1;
    public static final int OP_MULTIPLE_FILES = 2;
    public static final int OP_FOLDER = 3;

    private static final int MAX_DEPTH = 3;//for folder delete : do not delete
    private static final int MIN_FILE_SIZE = 300000000; //do not delete parent folder if currently deleted file is inferior to min file size
    private static final int MAX_FOLDER_SIZE = 30000000; //do not delete parent folder if this folder is bigger than that

    private final Handler mHandler;
    private final DeleteListener mListener;
    private final Context mContext;

    private MetaFile2 currentVideoFileToDelete;
    private long currentVideoFileToDeleteSize;

    private Integer counter = 0; // only for video files not for associated files

    // Nova fork (fast multi-delete): per-operation memoization. getAssociatedFiles
    // used to re-scan the whole season + show in the DB for EVERY episode, so
    // deleting a season paid that cost per file. Decisions are computed from the
    // pre-delete snapshot (all associated files are resolved before any deletion
    // in a batch), so caching within one Delete operation is exact.
    private final Map<String, Boolean> mSeasonExportCache = new HashMap<>();
    private final Map<Long, Boolean> mShowExportCache = new HashMap<>();

    /** Pure decision (unit-tested): season artwork goes only if this is the sole episode (or none listed). */
    static boolean isOnlyEpisode(List<Uri> episodeUris, Uri target) {
        if (episodeUris == null || episodeUris.isEmpty()) {
            return true;
        }
        for (Uri u : episodeUris) {
            if (!u.equals(target)) {
                return false;
            }
        }
        return true;
    }

    /** Pure decision (unit-tested): show artwork goes only if this is the sole season (or none listed). */
    static boolean isOnlySeason(List<Integer> seasonNumbers, int targetSeason) {
        if (seasonNumbers == null || seasonNumbers.isEmpty()) {
            return true;
        }
        for (Integer s : seasonNumbers) {
            if (s == null || s != targetSeason) {
                return false;
            }
        }
        return true;
    }

    /** Pure helper (unit-tested): MediaStore DATA IN-selection for a batch delete. */
    static String inSelection(int count) {
        StringBuilder sb = new StringBuilder("_data IN (");
        for (int i = 0; i < count; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append('?');
        }
        return sb.append(')').toString();
    }

    /** Pure helper (unit-tested): split paths into resolver-sized argument chunks. */
    static List<String[]> chunkArgs(List<String> paths, int chunkSize) {
        List<String[]> chunks = new ArrayList<>();
        if (paths == null) {
            return chunks;
        }
        for (int i = 0; i < paths.size(); i += chunkSize) {
            int end = Math.min(paths.size(), i + chunkSize);
            chunks.add(paths.subList(i, end).toArray(new String[0]));
        }
        return chunks;
    }

    public long getCurrentVideoFileToDeleteSize() {
        return currentVideoFileToDeleteSize;
    }

    public void setCurrentVideoFileToDeleteSize(long size) {
        this.currentVideoFileToDeleteSize = size;
    }

    public void completeSystemDelete(final List<Uri> uris, final boolean isSuccess, final int operationKind) {
        completeSystemDelete(uris, isSuccess, operationKind, currentVideoFileToDeleteSize);
    }

    public void completeSystemDelete(final List<Uri> uris, final boolean isSuccess, final int operationKind, final long deletedFileSize) {
        if (log.isDebugEnabled()) log.debug("completeSystemDelete: isSuccess {}, kind {}, deletedFileSize {}, uris {}", isSuccess, operationKind, deletedFileSize, uris);
        if (uris == null || uris.isEmpty()) {
            return;
        }
        if (deletedFileSize > 0) {
            this.currentVideoFileToDeleteSize = deletedFileSize;
        }
        if (!isSuccess) {
            if (mListener != null) {
                mHandler.post(() -> {
                    mListener.onDeleteVideoFailed(uris.get(0));
                });
            }
            return;
        }

        if (operationKind == OP_FOLDER) {
            deleteFolderOK(uris.get(0));
            return;
        }

        if (operationKind == OP_MULTIPLE_FILES || uris.size() > 1) {
            if (mListener != null) {
                mHandler.post(() -> {
                    if (log.isDebugEnabled()) log.debug("completeSystemDelete: multiple files deleted successfully");
                    mListener.onDeleteSuccess();
                });
            }
            return;
        }

        final Uri fileUri = uris.get(0);
        if (mListener != null) {
            new Thread(() -> {
                if (isLocal(fileUri)) {
                    if (log.isDebugEnabled()) log.debug("completeSystemDelete: local file/folder trying to delete if directory");
                    LocalStorageFileEditor editor = new LocalStorageFileEditor(fileUri, mContext);
                    editor.deleteDir(fileUri);
                }

                if (isLocal(fileUri) &&
                        !LocalStorageFileEditor.checkIfShouldNotTouchFolder(FileUtils.getParentUrl(fileUri))) {
                    long shouldIDelete = getFolderSizeAndStopOnMax(FileUtils.getParentUrl(fileUri), MAX_FOLDER_SIZE, 0, 0);
                    if ((currentVideoFileToDeleteSize > MIN_FILE_SIZE || shouldIDelete == 0) && MAX_FOLDER_SIZE > shouldIDelete && shouldIDelete >= 0) {
                        mHandler.post(() -> {
                            if (log.isDebugEnabled()) log.debug("completeSystemDelete onVideoFileRemoved ask for folder removal {}", fileUri);
                            mListener.onVideoFileRemoved(fileUri, true, FileUtils.getParentUrl(fileUri));
                        });
                    } else {
                        mHandler.post(() -> {
                            if (log.isDebugEnabled()) log.debug("completeSystemDelete onVideoFileRemoved {}", fileUri);
                            mListener.onVideoFileRemoved(fileUri, false, null);
                        });
                    }
                } else {
                    mHandler.post(() -> {
                        if (log.isDebugEnabled()) log.debug("completeSystemDelete onVideoFileRemoved {}", fileUri);
                        mListener.onVideoFileRemoved(fileUri, false, null);
                    });
                }
                mHandler.post(() -> {
                    if (log.isDebugEnabled()) log.debug("completeSystemDelete onDeleteSuccess {}", fileUri);
                    mListener.onDeleteSuccess();
                });
            }).start();
        }
    }

    public void deleteOK(List<Uri> fileUris) { // flush backlog
        if (log.isDebugEnabled()) log.debug("deleteOK: counter {}, fileUris {}", counter, fileUris);
        for (Uri uri : fileUris)
            deleteOK(uri);
    }

    public void deleteOK(Uri fileUri) {
        counter--;
        if (log.isDebugEnabled()) log.debug("deleteOK: {} counter {}", fileUri, counter);
        if (counter <= 0) {
            // sometimes we will want to delete parent folder, when empty or only filled with little files like subtitles or nfo
            // then, ask the user
            if (mListener != null) {
                new Thread(() -> {
                    if (isLocal(fileUri)) { // record if this is a directory being deleted for later
                        if (log.isDebugEnabled()) log.debug("deleteOK: locale file/folder trying to delete if directory");
                        LocalStorageFileEditor editor = new LocalStorageFileEditor(fileUri, mContext);
                        editor.deleteDir(fileUri);
                    }

                    if (isLocal(fileUri) &&
                            !LocalStorageFileEditor.checkIfShouldNotTouchFolder(FileUtils.getParentUrl(fileUri))) {
                        long shouldIDelete = getFolderSizeAndStopOnMax(FileUtils.getParentUrl(fileUri), MAX_FOLDER_SIZE, 0, 0);
                        if ((currentVideoFileToDeleteSize > MIN_FILE_SIZE || shouldIDelete == 0) && MAX_FOLDER_SIZE > shouldIDelete && shouldIDelete >= 0) {
                            mHandler.post(() -> {
                                if (log.isDebugEnabled()) log.debug("deleteOK onVideoFileRemoved ask for folder removal {}", fileUri);
                                mListener.onVideoFileRemoved(fileUri, true, FileUtils.getParentUrl(fileUri));
                            });
                        } else {
                            mHandler.post(() -> {
                                if (log.isDebugEnabled()) log.debug("deleteOK onVideoFileRemoved {}", fileUri);
                                mListener.onVideoFileRemoved(fileUri, false, null);
                            });
                        }
                    } else {
                        mHandler.post(() -> {
                            if (log.isDebugEnabled()) log.debug("deleteOK onVideoFileRemoved {}", fileUri);
                            mListener.onVideoFileRemoved(fileUri, false, null);
                        });
                    }
                    mHandler.post(() -> {
                        if (log.isDebugEnabled()) log.debug("deleteOK onDeleteSuccess {}", fileUri);
                        mListener.onDeleteSuccess();
                    });
                }).start();
            }
        }
    }

    public void deleteNOK(List<Uri> fileUris) { // flush backlog
        for (Uri uri : fileUris)
            deleteNOK(uri);
    }

    public void deleteNOK(Uri fileUri) {
        counter--;
        if (log.isDebugEnabled()) log.debug("deleteNOK: {} counter {}", fileUri, counter);
        if (counter == 0) {
            if (mListener != null)
                mHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (log.isDebugEnabled()) log.debug("deleteNOK onDeleteVideoFailed {}", fileUri);
                        mListener.onDeleteVideoFailed(fileUri);
                    }
                });
        }
    }

    public void deleteFolderOK(Uri folderUri) {
        if (log.isDebugEnabled()) log.debug("deleteFolderOK: {} counter {}", folderUri, counter);
        if (mListener != null)
            mHandler.post(() -> {
                if (log.isDebugEnabled()) log.debug("deleteFolder onFolderRemoved {}", folderUri);
                mListener.onFolderRemoved(folderUri);
            });
    }

    public void startMultipleDeleteProcess(final List<Uri> toDelete) { // Uri are only video files
        if (log.isDebugEnabled()) log.debug("startMultipleDeleteProcess: {}", ((toDelete != null) ? Arrays.toString(toDelete.toArray()) : null));
        new Thread(){
            public void run() {
                if (toDelete != null) {
                    counter += toDelete.size(); // this is not the number of files but block of files to process
                    if (log.isDebugEnabled()) log.debug("startMultipleDeleteProcess: counter {}", counter);
                    Boolean allUrisLocal = true;
                    List<Uri> toDeleteLocal = new ArrayList<>();
                    for (Uri toDeleteUri : toDelete) {
                        final Uri fileUri = toDeleteUri;
                        if (!isLocal(fileUri)) {
                            allUrisLocal = false;
                            NetworkScanner.removeVideos(mContext, fileUri);
                            // delete file
                            deleteFileAndAssociatedFiles(mContext, fileUri);
                        } else {
                            // sending intent to unindex the file
                            @SuppressWarnings("deprecation") // ACTION_MEDIA_SCANNER_SCAN_FILE as internal IPC (setPackage targets Nova's own receiver only)
                            Intent intent = new Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE, Uri.parse(VideoUtils.getMediaLibCompatibleFilepathFromUri(fileUri)));
                            intent.setPackage(ArchosUtils.getGlobalContext().getPackageName());
                            mContext.sendBroadcast(intent);
                            toDeleteLocal.add(fileUri);
                        }
                    }
                    if (log.isDebugEnabled()) log.debug("startMultipleDeleteProcess: all uris are local {}", allUrisLocal);
                    // delete local files in a batch
                    deleteLocalFilesAndAssociatedFiles(mContext, toDeleteLocal);
                }
            }
        }.start();
    }

    public interface DeleteListener{
        void onVideoFileRemoved(Uri videoFile, boolean askForFolderRemoval, Uri folderToDelete);
        void onDeleteVideoFailed(Uri videoFile);
        void onFolderRemoved(Uri folder);
        /**
         * when full delete process has finished -> called immediately after
         * onVideoFileRemoved() on single file delete or at the end of list
         * delete when multiple files to delete
         *
         */
        void onDeleteSuccess();
    }

    public Delete(DeleteListener listener, Context context){
        mHandler = new Handler(Looper.getMainLooper());
        mListener = listener;
        mContext = context != null ? context.getApplicationContext() : null;
    }

    public void deleteAssociatedNfoFiles(final Uri fileUri){ //when deleting a description, also delete Nfo
        if (log.isDebugEnabled()) log.debug("deleteAssociatedNfoFiles: {}", fileUri);
        new Thread(){
            public void run(){
                if(!UriUtils.isImplementedByFileCore(fileUri)||"upnp".equals(fileUri.getScheme())) //we can't delete files on upnp
                    return;
                List<Uri> toDelete = getAssociatedFiles(fileUri);
                if(toDelete!=null){
                    if (log.isDebugEnabled()) log.debug("deleteAssociatedNfoFiles: counter {}", counter);
                    for(Uri uri : toDelete){
                        try {
                            FileEditorFactory.getFileEditorForUrl(uri,mContext).delete();
                        } catch (Exception e) {
                            log.error("deleteAssociatedNfoFiles: caught Exception", e);
                        }
                    }
                }
            }
        }.start();
    }

    public void startDeleteProcess(final Uri fileUri){
        if (log.isDebugEnabled()) log.debug("startDeleteProcess: {}", fileUri);
        counter = 1; // one fileUri
        new Thread(){
            public void run(){
                currentVideoFileToDeleteSize = 0;
                //retieve video size
                MetaFile2 currentVideoFileToDelete = null;
                try {
                    currentVideoFileToDelete = MetaFileFactoryWithUpnp.getMetaFileForUrl(fileUri);
                } catch (Exception e) { }
                //sending intent to unindex the file
                if (isLocal(fileUri)) {
                    @SuppressWarnings("deprecation") // ACTION_MEDIA_SCANNER_SCAN_FILE as internal IPC (setPackage targets Nova's own receiver only)
                    Intent intent = new Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE,Uri.parse(VideoUtils.getMediaLibCompatibleFilepathFromUri(fileUri)));
                    intent.setPackage(ArchosUtils.getGlobalContext().getPackageName());
                    mContext.sendBroadcast(intent);
                } else
                    NetworkScanner.removeVideos(mContext, fileUri);
                if (currentVideoFileToDelete==null) {
                    deleteNOK(fileUri);
                    return;
                }
                currentVideoFileToDeleteSize = currentVideoFileToDelete.length();
                // async now
                deleteFileAndAssociatedFiles(mContext, fileUri);
            }
        }.start();
    }

    public void deleteFileAndAssociatedFiles(Context context, Uri fileUri) {
        if (! ("upnp".equals(fileUri.getScheme()) || "http".equals(fileUri.getScheme())) ) { // no delete with upnp or http
            if (log.isDebugEnabled()) log.debug("deleteFileAndAssociatedFiles: {}", fileUri);
            new Thread() {
                public void run() {
                    Boolean isDeleteOK;
                    // TODO if directory do not get associate files....
                    // Get list of all files (video and associated)
                    List<Uri> associatedFiles = getAssociatedFiles(fileUri);
                    // Do not forget to add the video file!
                    List<Uri> allFiles = new ArrayList<>(associatedFiles.size() + 1);
                    allFiles.add(fileUri);
                    allFiles.addAll(associatedFiles);
                    if (log.isDebugEnabled()) log.debug("deleteFileAndAssociatedFiles: counter {}", counter);
                    // Delete found associated files
                    for (Uri uri : allFiles) {
                        FileEditor editor = FileEditorFactory.getFileEditorForUrl(uri, context);
                        // delete feedback provided through boolean or exception handling
                        Boolean isLocaleFile = editor instanceof LocalStorageFileEditor;
                        try {
                            if (isLocaleFile) //delete from database
                                isDeleteOK = ((LocalStorageFileEditor) editor).deleteFileAndDatabase(context);
                            else {
                                NetworkScanner.removeVideos(context, uri);
                                isDeleteOK = editor.delete();
                                if (isDeleteOK == null)
                                    isDeleteOK = true; // smb and other editors are returning null otherwise throws exception
                            }
                            // ok only on main video file and if we have feedback already
                            if (isDeleteOK != null && uri == fileUri) deleteOK(fileUri);
                            if (log.isDebugEnabled()) log.debug("deleteFileAndAssociatedFiles: delete achieved {}, counter {}", uri, counter);
                        } catch (Exception e) {
                            log.error("deleteFileAndAssociatedFiles: failed to delete file {}, counter {}", uri, counter, e);
                            if (uri == fileUri) { // if failure is on main file
                                deleteNOK(fileUri);
                                log.error("deleteFileAndAssociatedFiles: failed to delete main file {}, counter {}", uri, counter, e);
                                return;
                            }
                        }
                        if (!isLocaleFile) { // no deferred feedback
                            if (log.isDebugEnabled()) log.debug("deleteFileAndAssociatedFiles: no localeFile counter {}", counter);
                        }
                    }
                    //delete subs
                    if (!FileUtils.isSlowRemote(fileUri)) {
                        SubtitleManager.deleteAssociatedSubs(fileUri, context);
                        XmlDb.deleteAssociatedResumeDatabase(fileUri);
                    }
                }
            }.start();
        }
    }

    /** Existing per-episode associated files only (fanart/poster/nfo candidates that exist). */
    private static List<Uri> getExistingPerEpisodeFiles(Uri fileUri) {
        List<Uri> result = new ArrayList<>();
        final Uri parentUri = FileUtils.getParentUrl(fileUri);
        if (parentUri == null) {
            return result;
        }
        final String filenameWithoutExtension = FileUtils.getFileNameWithoutExtension(fileUri);
        if (filenameWithoutExtension == null || filenameWithoutExtension.isEmpty()) {
            return result;
        }
        final String[] extensionsToClean = new String[]{
                "-fanart.archos.jpg",
                "-poster.archos.jpg",
                ".archos.nfo"
        };
        for (String extension : extensionsToClean) {
            Uri uri = FileUtils.relocateNfoAppPublicDirForNfoJpgFiles(
                    Uri.parse(parentUri.toString() + filenameWithoutExtension + extension));
            if (uri != null && uri.getPath() != null && new File(uri.getPath()).exists()) {
                result.add(uri);
            }
        }
        return result;
    }

    private static List<Uri> getExistingSubtitleUris(Uri videoUri) {
        List<Uri> result = new ArrayList<>();
        try {
            for (MetaFile2 sub : SubtitleManager.getSubtitleList(videoUri)) {
                if (sub != null && sub.getUri() != null) {
                    result.add(sub.getUri());
                }
            }
        } catch (Exception e) {
            log.error("getExistingSubtitleUris: failed for {}", videoUri, e);
        }
        return result;
    }

    private static void directDeleteQuiet(Context context, Uri uri) {
        try {
            new LocalStorageFileEditor(uri, context).deleteFileAndDatabase(context);
        } catch (Exception e) {
            log.error("directDeleteQuiet: failed to delete {}", uri, e);
        }
    }

    /** Batch-resolve MediaStore content URIs by DATA path (one chunked query instead of one per file). */
    private static Map<String, Uri> resolveContentUrisBatch(Context context, List<Uri> fileUris) {
        Map<String, Uri> result = new HashMap<>();
        if (context == null || fileUris == null || fileUris.isEmpty()) {
            return result;
        }
        List<String> paths = new ArrayList<>();
        for (Uri u : fileUris) {
            if (u != null && u.getPath() != null && !paths.contains(u.getPath())) {
                paths.add(u.getPath());
            }
        }
        if (paths.isEmpty()) {
            return result;
        }
        Uri base = MediaStore.Files.getContentUri("external");
        for (String[] args : chunkArgs(paths, 100)) {
            Cursor c = null;
            try {
                c = context.getContentResolver().query(base,
                        new String[]{MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DATA},
                        inSelection(args.length), args, null);
                if (c != null) {
                    int idIdx = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID);
                    int dataIdx = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATA);
                    while (c.moveToNext()) {
                        result.put(c.getString(dataIdx),
                                ContentUris.withAppendedId(base, c.getLong(idIdx)));
                    }
                }
            } catch (Exception e) {
                log.error("resolveContentUrisBatch: batch query failed, falling back per-file", e);
                for (String p : args) {
                    Uri cu = FileUtilsQ.getContentUri(Uri.parse("file://" + p));
                    if (cu != null) {
                        result.put(p, cu);
                    }
                }
            } finally {
                if (c != null) {
                    c.close();
                }
            }
        }
        return result;
    }

    /** Deferred cleanup: season/show shared artwork (memoized scans), after the system dialog launched. */
    private void deleteSeasonShowArtwork(Context context, List<Uri> fileUris, Set<String> includedPaths) {
        Set<String> done = new HashSet<>(includedPaths);
        for (Uri uri : fileUris) {
            for (Uri assoc : getAssociatedFiles(uri)) {
                String p = assoc.getPath();
                if (p == null || !done.add(p)) {
                    continue;
                }
                if ("file".equals(assoc.getScheme()) && !new File(p).exists()) {
                    continue;
                }
                directDeleteQuiet(context, assoc);
            }
        }
    }

    public void deleteLocalFilesAndAssociatedFiles(Context context, List<Uri> fileUris) {
        if (log.isDebugEnabled()) log.debug("deleteLocalFilesAndAssociatedFiles: {}", fileUris);
        new Thread() {
            public void run() {
                Boolean isDeleteOK;
                // Nova fork INSTANT-dialog ordering: resolve everything the ONE
                // Android delete request needs (videos + EXISTING per-episode
                // associated files + existing subtitles) with fast local checks
                // only — NO season/show scans — delete DB rows in one batch, then
                // launch the system "Allow Nova to delete" dialog immediately.
                // Season/show shared-artwork cleanup runs afterwards (deferred).
                deleteFromDatabaseBatch(context, fileUris);

                List<Uri> perEpisodeFiles = new ArrayList<>();
                for (Uri uri : fileUris) {
                    perEpisodeFiles.addAll(getExistingPerEpisodeFiles(uri));
                    if (!FileUtils.isSlowRemote(uri)) {
                        perEpisodeFiles.addAll(getExistingSubtitleUris(uri));
                    }
                }
                List<Uri> allFiles = new ArrayList<>(fileUris);
                allFiles.addAll(perEpisodeFiles);
                Map<String, Uri> resolved = resolveContentUrisBatch(context, allFiles);

                List<Uri> videoContentUris = new ArrayList<>();
                List<Uri> allContentUris = new ArrayList<>();
                Set<String> includedPaths = new HashSet<>();
                for (Uri uri : fileUris) {
                    Uri cu = uri.getPath() != null ? resolved.get(uri.getPath()) : null;
                    if (log.isDebugEnabled()) log.debug("deleteLocalFilesAndAssociatedFiles: video to be batch processed: {} -> contentUri {}", uri, cu);
                    // if contentUri is null file has already been deleted before...
                    if (cu != null) {
                        videoContentUris.add(cu);
                        allContentUris.add(cu);
                        includedPaths.add(uri.getPath());
                    } else {
                        deleteOK(uri);
                    }
                }
                for (Uri assoc : perEpisodeFiles) {
                    String p = assoc.getPath();
                    if (p == null || !includedPaths.add(p)) {
                        continue;
                    }
                    Uri cu = resolved.get(p);
                    if (cu != null) {
                        allContentUris.add(cu);
                    } else {
                        directDeleteQuiet(context, assoc);
                    }
                }
                for (Uri uri : fileUris) {
                    if (!FileUtils.isSlowRemote(uri)) {
                        XmlDb.deleteAssociatedResumeDatabase(uri);
                    }
                }
                if (log.isDebugEnabled()) log.debug("deleteLocalFilesAndAssociatedFiles: allContentUris {}", allContentUris);
                if (! allContentUris.isEmpty()) {
                    if (Build.VERSION.SDK_INT > 29) {
                        if (log.isDebugEnabled()) log.debug("deleteFile: delete failed -> going the Q way");
                        // isDeleteOK can be null since UI involved in Android Q+:
                        // deleteAll returns right after LAUNCHING the system dialog.
                        isDeleteOK = FileUtilsQ.deleteAll(FileUtilsQ.getDeleteLauncher(), allContentUris);
                        if (isDeleteOK != null && !isDeleteOK)
                            deleteNOK(videoContentUris);
                        else deleteOK(videoContentUris);
                    } else {
                        if (log.isDebugEnabled()) log.debug("deleteFile: delete failed -> going the traditional way");
                        for (Uri uri : fileUris) { // handle the video files separately
                            File fileToDelete = new File(uri.getPath());
                            ExternalSDFileWriter external = new ExternalSDFileWriter(mContext.getContentResolver(), fileToDelete);
                            try {
                                if (!external.delete()) deleteNOK(uri);
                                else deleteOK(uri);
                            } catch (IOException ioe) {
                                deleteNOK(uri);
                            }
                        }
                    }
                }
                // Deferred: season/show shared artwork cleanup (memoized scans),
                // now that the system dialog has been launched.
                deleteSeasonShowArtwork(context, fileUris, includedPaths);
            }
        }.start();
    }

    public void deleteFolder(final Uri uri){
        if (log.isDebugEnabled()) log.debug("deleteFolder: {}", uri);
        new Thread(){
            public void run() {
                try {
                    FileEditorFactory.getFileEditorForUrl(uri, mContext).delete();
                } catch (Exception e) { }
                deleteFolderOK(uri);
            }
        }.start();
    }

    private static long getFolderSizeAndStopOnMax(Uri toList, long maxSize, long currentSize, int currentDepth) {
        if(currentDepth>=MAX_DEPTH)
            return -1;
        if(currentSize<maxSize&&toList!=null){
            RawLister lister = RawListerFactoryWithUpnp.getRawListerForUrl(toList);
            try {
                List<MetaFile2> metaFiles = lister.getFileList();
                if(metaFiles!=null) {
                    for (MetaFile2 metaFile : metaFiles) {
                        long foundSize = 0;
                        if (metaFile.isDirectory())
                            foundSize = getFolderSizeAndStopOnMax(metaFile.getUri(), maxSize, currentSize, currentDepth++);
                        else
                            foundSize = metaFile.length();
                        if (foundSize == -1)// if foundSize==-1 (error) return error -> an error occured in size retrieval
                            return -1;
                        currentSize += foundSize;
                    }
                }
                else
                    return -1;
                if(currentSize>=maxSize)
                    return currentSize;
            } catch (IOException e) {
                currentSize = -1;
            }
            catch (SftpException e) {
                currentSize=-1;
            } catch (JSchException e) {
                currentSize=-1;
            } catch (AuthenticationException e) {
                currentSize=-1;
            }
        }

        return currentSize;
    }

    private boolean shouldDeleteSeasonExportedFiles(EpisodeTags tags, Uri fileUri) {
        String key = tags.getShowId() + "_" + tags.getSeason();
        Boolean cached = mSeasonExportCache.get(key);
        if (cached != null) {
            return cached;
        }
        boolean shouldDelete = true;
        EpisodesLoader episodesLoader = new EpisodesLoader(ArchosUtils.getGlobalContext(), tags.getShowId(), tags.getSeason(), false);
        Cursor cursor2 = episodesLoader.loadInBackground();
        if (cursor2 != null && cursor2.getCount() > 0) {
            List<Uri> episodeUris = new ArrayList<>();
            VideoCursorMapper videoCursorMapper2 = new VideoCursorMapper();
            videoCursorMapper2.bindColumns(cursor2);
            cursor2.moveToFirst();
            do {
                Episode episode2 = (Episode) videoCursorMapper2.bind(cursor2);
                episodeUris.add(Uri.parse(episode2.getFilePath()));
            } while (cursor2.moveToNext());
            shouldDelete = isOnlyEpisode(episodeUris, fileUri);
        }
        if (cursor2 != null) {
            cursor2.close();
        }
        mSeasonExportCache.put(key, shouldDelete);
        return shouldDelete;
    }

    private boolean shouldDeleteShowExportedFiles(EpisodeTags tags) {
        Boolean cached = mShowExportCache.get(tags.getShowId());
        if (cached != null) {
            return cached;
        }
        boolean shouldDelete = true;
        SeasonsLoader seasonLoader = new SeasonsLoader(ArchosUtils.getGlobalContext(), tags.getShowId());
        Cursor cursor3 = seasonLoader.loadInBackground();
        if (cursor3 != null && cursor3.getCount() > 0) {
            List<Integer> seasons = new ArrayList<>();
            SeasonCursorMapper seasonCursorMapper2 = new SeasonCursorMapper();
            seasonCursorMapper2.bindColumns(cursor3);
            cursor3.moveToFirst();
            do {
                Season season = (Season) seasonCursorMapper2.bind(cursor3);
                seasons.add(season.getSeasonNumber());
            } while (cursor3.moveToNext());
            shouldDelete = isOnlySeason(seasons, tags.getSeason());
        }
        if (cursor3 != null) {
            cursor3.close();
        }
        mShowExportCache.put(tags.getShowId(), shouldDelete);
        return shouldDelete;
    }

    /**
     * Nova fork: one chunked MediaStore row delete for the whole batch instead
     * of one resolver delete per file (falls back per-file on batch failure).
     */
    private static void deleteFromDatabaseBatch(Context context, List<Uri> fileUris) {
        if (context == null || fileUris == null || fileUris.isEmpty()) {
            return;
        }
        List<String> paths = new ArrayList<>(fileUris.size());
        for (Uri uri : fileUris) {
            if (uri != null && uri.getPath() != null) {
                paths.add(uri.getPath());
            }
        }
        if (paths.isEmpty()) {
            return;
        }
        Uri extUri = MediaStore.Files.getContentUri("external");
        for (String[] args : chunkArgs(paths, 100)) {
            try {
                context.getContentResolver().delete(extUri, inSelection(args.length), args);
            } catch (Exception e) {
                log.error("deleteFromDatabaseBatch: batch delete failed, falling back per-file", e);
                for (String p : args) {
                    try {
                        context.getContentResolver().delete(extUri,
                                MediaStore.MediaColumns.DATA + "=?", new String[]{p});
                    } catch (Exception ignored) {
                    }
                }
            }
        }
    }

    /**
     * Get all the files that are in the same directory and starting with the same name
     * @param fileUri
     * @return
     */
    private List<Uri> getAssociatedFiles(Uri fileUri) {
        // TODO if fileUri is a folder do not provide associatedFiles?
        List<Uri> result = new LinkedList<>();

        final Uri parentUri = FileUtils.getParentUrl(fileUri);
        if (parentUri==null) {
            return result;
        }

        final String filenameWithoutExtension = FileUtils.getFileNameWithoutExtension(fileUri);
        if (filenameWithoutExtension==null || filenameWithoutExtension.isEmpty()) {
            return result;
        }
        final String[] extensionsToClean = new String[] {
                "-fanart.archos.jpg",
                "-poster.archos.jpg",
                ".archos.nfo"
        };

        for (String extension : extensionsToClean) {
            // relocate uri for local files to writeable location to comply with API30
            Uri uri = FileUtils.relocateNfoAppPublicDirForNfoJpgFiles(Uri.parse(parentUri.toString() + filenameWithoutExtension + extension));
            if (uri!=null) { // is it possible?
                result.add(uri);
            }
        }
        if (Looper.myLooper() == null)
            Looper.prepare();

        //check if episode of a TV SHOW
        if("file".equals(fileUri.getScheme()))
            fileUri = Uri.parse(fileUri.getPath());
        SingleVideoLoader videoLoader = new SingleVideoLoader(ArchosUtils.getGlobalContext(), fileUri.toString());
        Cursor cursor = videoLoader.loadInBackground();

        if(cursor!=null&&cursor.getCount()>0){
            cursor.moveToFirst();
            VideoCursorMapper videoCursorMapper = new VideoCursorMapper();
            videoCursorMapper.bindColumns(cursor);
            Video video = (Video) videoCursorMapper.bind(cursor);

            if(video!=null && video instanceof Episode){

                EpisodeTags tags = (EpisodeTags) video.getFullScraperTags(ArchosUtils.getGlobalContext());
                if (tags != null) {
                    // Nova fork: season/show decisions memoized per operation (see fields above).
                    if (shouldDeleteSeasonExportedFiles(tags, fileUri)) {
                        //add season poster file
                        String formatedName = parentUri + NfoParser.getCustomSeasonPosterName(tags.getShowTitle(), tags.getSeason());
                        if (formatedName != null)
                            result.add(Uri.parse(formatedName));

                        if (shouldDeleteShowExportedFiles(tags)) {

                            //add show files
                            formatedName = NfoParser.getCustomShowNfoName(tags.getShowTitle());
                            if (formatedName != null)
                                result.add(Uri.parse(parentUri + formatedName));
                            formatedName = NfoParser.getCustomShowPosterName(tags.getShowTitle());
                            if (formatedName != null)
                                result.add(Uri.parse(parentUri + formatedName));
                            formatedName = NfoParser.getCustomShowBackdropName(tags.getShowTitle());
                            if (formatedName != null)
                                result.add(Uri.parse(parentUri + formatedName));
                        }
                    }
                }
            }
        }

        if (cursor != null) cursor.close();

        return result;
    }
}
