package com.s23.enhancements;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.util.Log;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

/**
 * Loads personal reminder photos for Pause Point from:
 * <ul>
 *     <li>a Gallery album / Favorites via {@link MediaStore},</li>
 *     <li>user-picked photos cached safely in internal storage, or</li>
 *     <li>Samsung Gallery's smart People &amp; Pets categorization via {@code content://secmedia/cmh/*}.</li>
 * </ul>
 */
public final class PausePointPhotos {

    private static final String TAG = "S23Enhancer";
    private static final String PICKED_DIR_NAME = "pause_point_photos";
    private static final String PERSON_CACHE_FILE = "pause_point_person_cache.txt";
    private static final long PERSON_CACHE_TTL_MS = 6L * 60L * 60L * 1000L;
    private static final int MAX_PICKED_PHOTOS = 30;
    private static final int IMPORT_MAX_DIM = 1280;
    private static final int MIN_UNNAMED_CLUSTER_PHOTOS = 3;
    private static final int MAX_PERSON_DECODE_ATTEMPTS = 8;
    private static final int MEDIASTORE_ID_CHUNK = 200;
    private static final Random RNG = new Random();
    private static final Object PERSON_CACHE_LOCK = new Object();
    private static final Object PICKED_LOCK = new Object();

    private static final Pattern PERSON_KEY_PATTERN =
            Pattern.compile("^(person|facegroup|pet|petgroup):[1-9][0-9]{0,9}$");

    private static final String[] IMAGE_EXTENSIONS = {
            ".jpg", ".jpeg", ".png", ".webp", ".heic", ".heif", ".gif", ".bmp", ".dng"
    };

    private static final String DELIM_PERSONS = "===SEC_PERSONS===";
    private static final String DELIM_FACES = "===SEC_FACES===";
    private static final String DELIM_PETS = "===SEC_PETS===";
    private static final String DELIM_PET_RECTS = "===SEC_PET_RECTS===";

    private static final String[] PROJ_ID_NAME = {"_id", "name"};
    private static final String[] PROJ_FACES = {"person_id", "group_id", "hide", "orientation", "data"};
    private static final String[] PROJ_PET_RECTS = {"cluster_info_id", "group_id", "hide", "orientation", "media_id"};
    private static final String[] PROJ_CACHE_FACES = {"hide", "orientation", "data"};
    private static final String[] PROJ_CACHE_PETS = {"hide", "orientation", "media_id"};

    private static final AtomicBoolean sPersonRefreshRunning = new AtomicBoolean(false);
    private static volatile String sLastShownKey;

    public static final class AlbumEntry {
        public final String id;
        public final String name;
        public final int count;

        public AlbumEntry(String id, String name, int count) {
            this.id = id;
            this.name = name;
            this.count = count;
        }
    }

    public static final class PersonEntry {
        public final String id;
        public final String name;
        public final boolean isPet;
        public final boolean named;
        public final int count;

        public PersonEntry(String id, String name, boolean isPet, boolean named, int count) {
            this.id = id;
            this.name = name;
            this.isPet = isPet;
            this.named = named;
            this.count = count;
        }
    }

    private static final class PersonCacheData {
        final String key;
        final long timestampMs;
        final List<String> entries;

        PersonCacheData(String key, long timestampMs, List<String> entries) {
            this.key = key;
            this.timestampMs = timestampMs;
            this.entries = entries;
        }
    }

    private PausePointPhotos() {
    }

    /** True for validated {@code kind:<positiveNumericId>} Samsung Gallery people/pet keys. */
    public static boolean isValidPersonKey(String key) {
        return key != null && PERSON_KEY_PATTERN.matcher(key).matches();
    }

    /** True when {@code path} looks like a supported still-image file (excludes videos). */
    public static boolean isImagePath(String path) {
        if (path == null) return false;
        String trimmed = path.trim();
        if (trimmed.isEmpty() || "NULL".equals(trimmed)) return false;
        String lower = trimmed.toLowerCase(Locale.ROOT);
        for (String ext : IMAGE_EXTENSIONS) {
            if (lower.endsWith(ext)) return true;
        }
        return false;
    }

    /**
     * Parses rows from Android's {@code content query --projection c0:c1:...:last} output.
     * Matching keys in exact projection order preserves commas, spaces, and UTF-8 text in the
     * last column (e.g. {@code name} or {@code data}).
     */
    public static List<Map<String, String>> parseContentQueryRows(String output, String[] columns) {
        List<Map<String, String>> rows = new ArrayList<>();
        if (output == null || output.isEmpty() || columns == null || columns.length == 0) {
            return rows;
        }
        String[] lines = output.split("\r?\n");
        String firstKey = columns[0] + "=";
        for (String rawLine : lines) {
            if (!rawLine.startsWith("Row: ")) continue;
            int spaceAfterIndex = rawLine.indexOf(' ', 5);
            if (spaceAfterIndex < 0) continue;
            String body = rawLine.substring(spaceAfterIndex + 1);
            if (!body.startsWith(firstKey)) continue;

            int[] keyStarts = new int[columns.length];
            int[] valStarts = new int[columns.length];
            keyStarts[0] = 0;
            valStarts[0] = firstKey.length();
            int searchFrom = valStarts[0];
            boolean ok = true;
            for (int i = 1; i < columns.length; i++) {
                String marker = ", " + columns[i] + "=";
                int idx = body.indexOf(marker, searchFrom);
                if (idx < 0) {
                    ok = false;
                    break;
                }
                keyStarts[i] = idx;
                valStarts[i] = idx + marker.length();
                searchFrom = valStarts[i];
            }
            if (!ok) continue;

            Map<String, String> row = new LinkedHashMap<>();
            for (int i = 0; i < columns.length; i++) {
                int valEnd = (i + 1 < columns.length) ? keyStarts[i + 1] : body.length();
                String val = body.substring(valStarts[i], valEnd);
                if ("NULL".equals(val)) {
                    val = null;
                }
                row.put(columns[i], val);
            }
            rows.add(row);
        }
        return rows;
    }

    private static File pickedDir(Context ctx) {
        File dir = new File(ctx.getFilesDir(), PICKED_DIR_NAME);
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return dir;
    }

    private static File personCacheFile(Context ctx) {
        return new File(ctx.getFilesDir(), PERSON_CACHE_FILE);
    }

    /** Returns count of locally cached user-picked reminder photos. */
    public static int countPickedPhotos(Context ctx) {
        if (ctx == null) return 0;
        synchronized (PICKED_LOCK) {
            File dir = new File(ctx.getFilesDir(), PICKED_DIR_NAME);
            File[] files = dir.listFiles((d, name) -> name.endsWith(".jpg"));
            return files != null ? files.length : 0;
        }
    }

    /** Removes all locally cached user-picked reminder photos. */
    public static void clearPickedPhotos(Context ctx) {
        if (ctx == null) return;
        synchronized (PICKED_LOCK) {
            File dir = new File(ctx.getFilesDir(), PICKED_DIR_NAME);
            File[] files = dir.listFiles();
            if (files == null) return;
            for (File f : files) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        }
    }

    /** Removes the cached Samsung Gallery person/pet candidate list. */
    public static void clearPersonCache(Context ctx) {
        if (ctx == null) return;
        synchronized (PERSON_CACHE_LOCK) {
            File f = personCacheFile(ctx);
            if (f.exists()) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        }
    }

    /**
     * Replaces cached user-picked photos with downscaled copies of {@code uris} so they remain
     * readable indefinitely without temporary Photo Picker URI grant expiry.
     */
    public static int importPickedUris(Context ctx, List<Uri> uris) {
        if (ctx == null || uris == null || uris.isEmpty()) return 0;
        synchronized (PICKED_LOCK) {
            clearPickedPhotos(ctx);
            File dir = pickedDir(ctx);
            int saved = 0;
            int limit = Math.min(uris.size(), MAX_PICKED_PHOTOS);
            for (int i = 0; i < limit; i++) {
                Uri uri = uris.get(i);
                if (uri == null) continue;
                Bitmap bmp = decodeUri(ctx.getContentResolver(), uri, IMPORT_MAX_DIM, 0);
                if (bmp == null) continue;
                File out = new File(dir, "photo_" + i + ".jpg");
                File tmp = null;
                boolean ok = false;
                try {
                    tmp = File.createTempFile("pick_", ".tmp", dir);
                    try (FileOutputStream fos = new FileOutputStream(tmp)) {
                        ok = bmp.compress(Bitmap.CompressFormat.JPEG, 85, fos);
                    }
                    if (ok && tmp.renameTo(out)) {
                        saved++;
                    } else {
                        //noinspection ResultOfMethodCallIgnored
                        tmp.delete();
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "PausePointPhotos save failed: " + t.getMessage());
                    if (tmp != null) {
                        //noinspection ResultOfMethodCallIgnored
                        tmp.delete();
                    }
                } finally {
                    bmp.recycle();
                }
            }
            return saved;
        }
    }

    /** Lists Gallery albums (plus a Favorites entry when present) sorted by photo count. */
    public static List<AlbumEntry> listAlbums(Context ctx, String favoritesLabel) {
        List<AlbumEntry> result = new ArrayList<>();
        if (ctx == null) return result;
        ContentResolver cr = ctx.getContentResolver();
        List<String> cols = new ArrayList<>();
        cols.add(MediaStore.Images.Media.BUCKET_ID);
        cols.add(MediaStore.Images.Media.BUCKET_DISPLAY_NAME);
        boolean hasFav = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R;
        if (hasFav) cols.add(MediaStore.MediaColumns.IS_FAVORITE);

        int favCount = 0;
        Map<String, String> names = new LinkedHashMap<>();
        Map<String, Integer> counts = new LinkedHashMap<>();
        try (Cursor c = cr.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                cols.toArray(new String[0]),
                null,
                null,
                null)) {
            if (c != null) {
                int idCol = c.getColumnIndex(MediaStore.Images.Media.BUCKET_ID);
                int nameCol = c.getColumnIndex(MediaStore.Images.Media.BUCKET_DISPLAY_NAME);
                int favCol = hasFav ? c.getColumnIndex(MediaStore.MediaColumns.IS_FAVORITE) : -1;
                while (c.moveToNext()) {
                    if (favCol >= 0 && c.getInt(favCol) == 1) {
                        favCount++;
                    }
                    if (idCol < 0) continue;
                    String bid = c.getString(idCol);
                    if (bid == null || bid.isEmpty()) continue;
                    String bname = nameCol >= 0 ? c.getString(nameCol) : null;
                    if (bname == null || bname.trim().isEmpty()) bname = bid;
                    names.putIfAbsent(bid, bname);
                    Integer prev = counts.get(bid);
                    counts.put(bid, prev == null ? 1 : prev + 1);
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "PausePointPhotos listAlbums failed: " + t.getMessage());
            return result;
        }

        List<AlbumEntry> buckets = new ArrayList<>();
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            buckets.add(new AlbumEntry(e.getKey(), names.get(e.getKey()), e.getValue()));
        }
        Collections.sort(buckets, (a, b) -> {
            int cmp = Integer.compare(b.count, a.count);
            return cmp != 0 ? cmp : a.name.compareToIgnoreCase(b.name);
        });
        if (favCount > 0) {
            result.add(new AlbumEntry(PausePointPolicy.ALBUM_FAVORITES, favoritesLabel, favCount));
        }
        result.addAll(buckets);
        return result;
    }

    /**
     * Queries Samsung Gallery's smart People &amp; Pets categorization via root
     * {@code content://secmedia/cmh/*} in a single shell invocation.
     */
    public static List<PersonEntry> listGalleryPeopleAndPets(Context ctx,
                                                             String unnamedPersonFmt,
                                                             String unnamedPetFmt) {
        List<PersonEntry> result = new ArrayList<>();
        if (ctx == null) return result;
        String cmd = "echo " + DELIM_PERSONS
                + "; content query --uri content://secmedia/cmh/persons --projection _id:name 2>/dev/null"
                + "; echo " + DELIM_FACES
                + "; content query --uri content://secmedia/cmh/faces --projection person_id:group_id:hide:orientation:data 2>/dev/null"
                + "; echo " + DELIM_PETS
                + "; content query --uri content://secmedia/cmh/cluster_info --projection _id:name 2>/dev/null"
                + "; echo " + DELIM_PET_RECTS
                + "; content query --uri content://secmedia/cmh/cluster_rect --projection cluster_info_id:group_id:hide:orientation:media_id 2>/dev/null";
        String out = ShellExec.captureSu(cmd);
        if (out == null || out.isEmpty()) return result;

        String personsRaw = extractSection(out, DELIM_PERSONS, DELIM_FACES);
        String facesRaw = extractSection(out, DELIM_FACES, DELIM_PETS);
        String petsRaw = extractSection(out, DELIM_PETS, DELIM_PET_RECTS);
        String petRectsRaw = extractSection(out, DELIM_PET_RECTS, null);

        Map<Integer, String> personNames = parseIdNameMap(personsRaw);
        Map<Integer, String> petNames = parseIdNameMap(petsRaw);

        Map<String, Set<String>> namedPersonPaths = new LinkedHashMap<>();
        Map<String, Set<String>> unnamedFaceGroupPaths = new LinkedHashMap<>();
        for (Map<String, String> row : parseContentQueryRows(facesRaw, PROJ_FACES)) {
            if (isHidden(row.get("hide"))) continue;
            String data = row.get("data");
            if (!isImagePath(data)) continue;
            int personId = parsePositiveInt(row.get("person_id"));
            int groupId = parsePositiveInt(row.get("group_id"));
            if (personId > 1 && hasNonEmpty(personNames.get(personId))) {
                String key = "person:" + personId;
                namedPersonPaths.computeIfAbsent(key, k -> new LinkedHashSet<>()).add(data);
            } else if (groupId > 0) {
                String key = "facegroup:" + groupId;
                unnamedFaceGroupPaths.computeIfAbsent(key, k -> new LinkedHashSet<>()).add(data);
            }
        }

        Map<String, Set<Long>> namedPetIds = new LinkedHashMap<>();
        Map<String, Set<Long>> unnamedPetGroupIds = new LinkedHashMap<>();
        Set<Long> allPetMediaIds = new LinkedHashSet<>();
        for (Map<String, String> row : parseContentQueryRows(petRectsRaw, PROJ_PET_RECTS)) {
            if (isHidden(row.get("hide"))) continue;
            long mediaId = parsePositiveLong(row.get("media_id"));
            if (mediaId <= 0L) continue;
            int clusterId = parsePositiveInt(row.get("cluster_info_id"));
            int groupId = parsePositiveInt(row.get("group_id"));
            if (clusterId > 1 && hasNonEmpty(petNames.get(clusterId))) {
                String key = "pet:" + clusterId;
                namedPetIds.computeIfAbsent(key, k -> new LinkedHashSet<>()).add(mediaId);
                allPetMediaIds.add(mediaId);
            } else if (groupId > 0) {
                String key = "petgroup:" + groupId;
                unnamedPetGroupIds.computeIfAbsent(key, k -> new LinkedHashSet<>()).add(mediaId);
                allPetMediaIds.add(mediaId);
            }
        }
        Set<Long> validPetImages = filterValidImageMediaIds(ctx, allPetMediaIds);

        List<PersonEntry> named = new ArrayList<>();
        for (Map.Entry<String, Set<String>> e : namedPersonPaths.entrySet()) {
            int count = e.getValue().size();
            if (count < 1) continue;
            int pid = parsePositiveInt(e.getKey().substring("person:".length()));
            named.add(new PersonEntry(e.getKey(), personNames.get(pid).trim(), false, true, count));
        }
        for (Map.Entry<String, Set<Long>> e : namedPetIds.entrySet()) {
            int count = 0;
            for (Long id : e.getValue()) {
                if (validPetImages.contains(id)) count++;
            }
            if (count < 1) continue;
            int cid = parsePositiveInt(e.getKey().substring("pet:".length()));
            named.add(new PersonEntry(e.getKey(), petNames.get(cid).trim(), true, true, count));
        }
        Collections.sort(named, (a, b) -> {
            int cmp = Integer.compare(b.count, a.count);
            return cmp != 0 ? cmp : a.name.compareToIgnoreCase(b.name);
        });

        List<PersonEntry> unnamed = new ArrayList<>();
        List<Map.Entry<String, Set<String>>> fgList = new ArrayList<>(unnamedFaceGroupPaths.entrySet());
        Collections.sort(fgList, (a, b) -> Integer.compare(b.getValue().size(), a.getValue().size()));
        int personIdx = 1;
        for (Map.Entry<String, Set<String>> e : fgList) {
            int count = e.getValue().size();
            if (count < MIN_UNNAMED_CLUSTER_PHOTOS) continue;
            String label = String.format(Locale.getDefault(), unnamedPersonFmt, personIdx++);
            unnamed.add(new PersonEntry(e.getKey(), label, false, false, count));
        }

        List<Map.Entry<String, Integer>> pgList = new ArrayList<>();
        for (Map.Entry<String, Set<Long>> e : unnamedPetGroupIds.entrySet()) {
            int count = 0;
            for (Long id : e.getValue()) {
                if (validPetImages.contains(id)) count++;
            }
            if (count >= MIN_UNNAMED_CLUSTER_PHOTOS) {
                pgList.add(new java.util.AbstractMap.SimpleEntry<>(e.getKey(), count));
            }
        }
        Collections.sort(pgList, (a, b) -> Integer.compare(b.getValue(), a.getValue()));
        int petIdx = 1;
        for (Map.Entry<String, Integer> e : pgList) {
            String label = String.format(Locale.getDefault(), unnamedPetFmt, petIdx++);
            unnamed.add(new PersonEntry(e.getKey(), label, true, false, e.getValue()));
        }
        Collections.sort(unnamed, (a, b) -> Integer.compare(b.count, a.count));

        result.addAll(named);
        result.addAll(unnamed);
        return result;
    }

    /**
     * Queries and caches candidate photo references for {@code personKey} inside app storage so
     * Pause Point displays a photo immediately without invoking {@code su} on every app launch.
     */
    public static int refreshPersonCache(Context ctx, String personKey) {
        if (ctx == null || !isValidPersonKey(personKey)) return 0;
        int sep = personKey.indexOf(':');
        String kind = personKey.substring(0, sep);
        String numId = personKey.substring(sep + 1);
        Set<String> dedup = new LinkedHashSet<>();

        String cmd;
        boolean isFace = "person".equals(kind) || "facegroup".equals(kind);
        if (isFace) {
            String whereCol = "person".equals(kind) ? "person_id" : "group_id";
            cmd = "content query --uri content://secmedia/cmh/faces"
                    + " --projection hide:orientation:data"
                    + " --where " + whereCol + "=" + numId;
        } else {
            String whereCol = "pet".equals(kind) ? "cluster_info_id" : "group_id";
            cmd = "content query --uri content://secmedia/cmh/cluster_rect"
                    + " --projection hide:orientation:media_id"
                    + " --where " + whereCol + "=" + numId;
        }

        String out = ShellExec.captureSu(cmd);
        if (isFace) {
            Map<String, Integer> pathToOri = new LinkedHashMap<>();
            for (Map<String, String> row : parseContentQueryRows(out, PROJ_CACHE_FACES)) {
                if (isHidden(row.get("hide"))) continue;
                String data = row.get("data");
                if (!isImagePath(data)) continue;
                if (data.indexOf('\n') >= 0 || data.indexOf('\r') >= 0) continue;
                int ori = parseOrientation(row.get("orientation"));
                pathToOri.putIfAbsent(data, ori);
            }
            for (Map.Entry<String, Integer> e : pathToOri.entrySet()) {
                dedup.add("path:" + e.getValue() + ":" + e.getKey());
            }
        } else {
            Map<Long, Integer> idToOri = new LinkedHashMap<>();
            for (Map<String, String> row : parseContentQueryRows(out, PROJ_CACHE_PETS)) {
                if (isHidden(row.get("hide"))) continue;
                long mediaId = parsePositiveLong(row.get("media_id"));
                if (mediaId <= 0L) continue;
                int ori = parseOrientation(row.get("orientation"));
                idToOri.putIfAbsent(mediaId, ori);
            }
            Set<Long> validImages = filterValidImageMediaIds(ctx, idToOri.keySet());
            for (Map.Entry<Long, Integer> e : idToOri.entrySet()) {
                if (validImages.contains(e.getKey())) {
                    dedup.add("id:" + e.getKey() + ":" + e.getValue());
                }
            }
        }

        synchronized (PERSON_CACHE_LOCK) {
            File target = personCacheFile(ctx);
            File tmp = null;
            try {
                tmp = File.createTempFile("pause_person_", ".tmp", ctx.getFilesDir());
                try (BufferedWriter w = new BufferedWriter(
                        new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8))) {
                    w.write("key=" + personKey);
                    w.newLine();
                    w.write("ts=" + System.currentTimeMillis());
                    w.newLine();
                    for (String line : dedup) {
                        w.write(line);
                        w.newLine();
                    }
                }
                if (!tmp.renameTo(target)) {
                    //noinspection ResultOfMethodCallIgnored
                    tmp.delete();
                    return 0;
                }
            } catch (Throwable t) {
                Log.w(TAG, "PausePointPhotos cache write failed: " + t.getMessage());
                if (tmp != null) {
                    //noinspection ResultOfMethodCallIgnored
                    tmp.delete();
                }
                return 0;
            }
        }
        return dedup.size();
    }

    /** Filters {@code mediaIds} to IDs present in {@link MediaStore.Images.Media} (excluding videos). */
    private static Set<Long> filterValidImageMediaIds(Context ctx, Set<Long> mediaIds) {
        if (mediaIds == null || mediaIds.isEmpty()) return Collections.emptySet();
        Set<Long> valid = new LinkedHashSet<>();
        List<Long> all = new ArrayList<>(mediaIds);
        ContentResolver cr = ctx.getContentResolver();
        try {
            for (int start = 0; start < all.size(); start += MEDIASTORE_ID_CHUNK) {
                int end = Math.min(all.size(), start + MEDIASTORE_ID_CHUNK);
                StringBuilder sel = new StringBuilder(MediaStore.Images.Media._ID + " IN (");
                String[] args = new String[end - start];
                for (int i = start; i < end; i++) {
                    if (i > start) sel.append(',');
                    sel.append('?');
                    args[i - start] = String.valueOf(all.get(i));
                }
                sel.append(')');
                try (Cursor c = cr.query(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        new String[]{MediaStore.Images.Media._ID},
                        sel.toString(),
                        args,
                        null)) {
                    if (c == null) return mediaIds;
                    while (c.moveToNext()) {
                        valid.add(c.getLong(0));
                    }
                }
            }
            return valid;
        } catch (Throwable ignored) {
            return mediaIds;
        }
    }

    /** Backwards-compatible overload for callers without a person/pet key. */
    public static Bitmap loadRandomPhoto(Context ctx, int photoMode, String albumId, int maxDimPx) {
        return loadRandomPhoto(ctx, photoMode, albumId, "", maxDimPx);
    }

    /** Loads a random bitmap for the configured Pause Point photo mode; null if none available. */
    public static Bitmap loadRandomPhoto(Context ctx,
                                         int photoMode,
                                         String albumId,
                                         String personId,
                                         int maxDimPx) {
        if (ctx == null || photoMode == PausePointPolicy.PHOTO_MODE_NONE) return null;
        if (photoMode == PausePointPolicy.PHOTO_MODE_PICKED) {
            return loadRandomPicked(ctx, maxDimPx);
        }
        if (photoMode == PausePointPolicy.PHOTO_MODE_ALBUM && albumId != null && !albumId.isEmpty()) {
            return loadRandomFromAlbum(ctx, albumId, maxDimPx);
        }
        if (photoMode == PausePointPolicy.PHOTO_MODE_PERSON_PET && isValidPersonKey(personId)) {
            return loadRandomFromPersonPet(ctx, personId, maxDimPx);
        }
        return null;
    }

    private static Bitmap loadRandomFromPersonPet(Context ctx, String personId, int maxDimPx) {
        PersonCacheData cache = readPersonCache(ctx);
        if (cache == null || !personId.equals(cache.key)) {
            refreshPersonCache(ctx, personId);
            cache = readPersonCache(ctx);
        } else if (System.currentTimeMillis() - cache.timestampMs > PERSON_CACHE_TTL_MS) {
            if (sPersonRefreshRunning.compareAndSet(false, true)) {
                final Context appCtx = ctx.getApplicationContext();
                Thread t = new Thread(() -> {
                    try {
                        refreshPersonCache(appCtx, personId);
                    } finally {
                        sPersonRefreshRunning.set(false);
                    }
                }, "s23enh-cmh-refresh");
                t.setDaemon(true);
                t.setPriority(Thread.MIN_PRIORITY);
                t.start();
            }
        }
        if (cache == null || cache.entries.isEmpty()) return null;

        List<String> pool = cache.entries;
        int attempts = Math.min(MAX_PERSON_DECODE_ATTEMPTS, pool.size());
        Set<Integer> tried = new LinkedHashSet<>();
        ContentResolver cr = ctx.getContentResolver();
        for (int a = 0; a < attempts; a++) {
            int idx = (a == 0)
                    ? pickIndexAvoidingRepeat(pool.size(), i -> "cmh:" + pool.get(i))
                    : RNG.nextInt(pool.size());
            if (!tried.add(idx)) {
                idx = -1;
                for (int j = 0; j < pool.size(); j++) {
                    if (tried.add(j)) {
                        idx = j;
                        break;
                    }
                }
                if (idx < 0) break;
            }
            String entry = pool.get(idx);
            Bitmap bmp = decodePersonEntry(cr, entry, maxDimPx);
            if (bmp != null) {
                sLastShownKey = "cmh:" + entry;
                return bmp;
            }
        }
        return null;
    }

    private static Bitmap decodePersonEntry(ContentResolver cr, String entry, int maxDimPx) {
        if (entry == null) return null;
        if (entry.startsWith("id:")) {
            int second = entry.indexOf(':', 3);
            if (second <= 3) return null;
            long mediaId = parsePositiveLong(entry.substring(3, second));
            int ori = parseOrientation(entry.substring(second + 1));
            if (mediaId <= 0L) return null;
            Uri uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, mediaId);
            return decodeUri(cr, uri, maxDimPx, ori);
        }
        if (entry.startsWith("path:")) {
            int second = entry.indexOf(':', 5);
            if (second <= 5) return null;
            int ori = parseOrientation(entry.substring(5, second));
            String filePath = entry.substring(second + 1);
            if (!isImagePath(filePath)) return null;
            Uri mediaUri = lookupMediaStoreUriByPath(cr, filePath);
            if (mediaUri != null) {
                Bitmap bmp = decodeUri(cr, mediaUri, maxDimPx, ori);
                if (bmp != null) return bmp;
            }
            File f = new File(filePath);
            if (f.exists() && f.canRead()) {
                Bitmap bmp = decodeFile(f, maxDimPx);
                if (bmp != null) return rotateBitmapIfNeeded(bmp, f, ori);
            }
        }
        return null;
    }

    private static Uri lookupMediaStoreUriByPath(ContentResolver cr, String filePath) {
        try (Cursor c = cr.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                new String[]{MediaStore.Images.Media._ID},
                MediaStore.Images.Media.DATA + " = ?",
                new String[]{filePath},
                null)) {
            if (c != null && c.moveToFirst()) {
                long id = c.getLong(0);
                if (id > 0L) {
                    return ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id);
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static PersonCacheData readPersonCache(Context ctx) {
        synchronized (PERSON_CACHE_LOCK) {
            File file = personCacheFile(ctx);
            if (!file.exists()) return null;
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
                String keyLine = r.readLine();
                String tsLine = r.readLine();
                if (keyLine == null || !keyLine.startsWith("key=")
                        || tsLine == null || !tsLine.startsWith("ts=")) {
                    return null;
                }
                String key = keyLine.substring(4).trim();
                long ts = Long.parseLong(tsLine.substring(3).trim());
                List<String> entries = new ArrayList<>();
                String line;
                while ((line = r.readLine()) != null) {
                    if (!line.isEmpty()) entries.add(line);
                }
                return new PersonCacheData(key, ts, entries);
            } catch (Throwable ignored) {
                return null;
            }
        }
    }

    private static Bitmap loadRandomPicked(Context ctx, int maxDimPx) {
        File chosen;
        synchronized (PICKED_LOCK) {
            File dir = new File(ctx.getFilesDir(), PICKED_DIR_NAME);
            File[] files = dir.listFiles((d, name) -> name.endsWith(".jpg"));
            if (files == null || files.length == 0) return null;
            chosen = files[pickIndexAvoidingRepeat(files.length, i -> files[i].getName())];
            sLastShownKey = chosen.getName();
        }
        return decodeFile(chosen, maxDimPx);
    }

    private static Bitmap loadRandomFromAlbum(Context ctx, String albumId, int maxDimPx) {
        ContentResolver cr = ctx.getContentResolver();
        String selection;
        String[] selectionArgs;
        if (PausePointPolicy.ALBUM_FAVORITES.equals(albumId)) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null;
            selection = MediaStore.MediaColumns.IS_FAVORITE + " = 1";
            selectionArgs = null;
        } else {
            selection = MediaStore.Images.Media.BUCKET_ID + " = ?";
            selectionArgs = new String[]{albumId};
        }
        String[] projection = {
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.ORIENTATION
        };
        List<long[]> items = new ArrayList<>();
        try (Cursor c = cr.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                null)) {
            if (c != null) {
                int idCol = c.getColumnIndex(MediaStore.Images.Media._ID);
                int oriCol = c.getColumnIndex(MediaStore.Images.Media.ORIENTATION);
                while (c.moveToNext()) {
                    if (idCol < 0) continue;
                    long id = c.getLong(idCol);
                    long ori = oriCol >= 0 ? c.getInt(oriCol) : 0;
                    items.add(new long[]{id, ori});
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "PausePointPhotos album query failed: " + t.getMessage());
            return null;
        }
        if (items.isEmpty()) return null;
        int idx = pickIndexAvoidingRepeat(items.size(), i -> "media:" + items.get(i)[0]);
        long[] chosen = items.get(idx);
        sLastShownKey = "media:" + chosen[0];
        Uri uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, chosen[0]);
        return decodeUri(cr, uri, maxDimPx, (int) chosen[1]);
    }

    private interface KeyLookup {
        String keyAt(int index);
    }

    private static int pickIndexAvoidingRepeat(int count, KeyLookup lookup) {
        if (count <= 1) return 0;
        String last = sLastShownKey;
        for (int attempt = 0; attempt < 4; attempt++) {
            int idx = RNG.nextInt(count);
            if (last == null || !last.equals(lookup.keyAt(idx))) {
                return idx;
            }
        }
        return RNG.nextInt(count);
    }

    private static Bitmap decodeFile(File file, int maxDimPx) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, maxDimPx);
            return BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Bitmap rotateBitmapIfNeeded(Bitmap bmp, File file, int rotationDeg) {
        int deg = rotationDeg;
        if (deg == 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                android.media.ExifInterface exif = new android.media.ExifInterface(file.getAbsolutePath());
                deg = exifRotationDeg(exif.getAttributeInt(
                        android.media.ExifInterface.TAG_ORIENTATION,
                        android.media.ExifInterface.ORIENTATION_NORMAL));
            } catch (Throwable ignored) {
            }
        }
        if (deg == 0) return bmp;
        try {
            Matrix m = new Matrix();
            m.postRotate(deg);
            Bitmap rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), m, true);
            if (rotated != bmp) bmp.recycle();
            return rotated;
        } catch (Throwable t) {
            Log.w(TAG, "PausePointPhotos rotate failed: " + t.getMessage());
            return bmp;
        }
    }

    private static Bitmap decodeUri(ContentResolver cr, Uri uri, int maxDimPx, int rotationDeg) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream is = cr.openInputStream(uri)) {
                if (is == null) return null;
                BitmapFactory.decodeStream(is, null, bounds);
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;

            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, maxDimPx);
            Bitmap bmp;
            try (InputStream is = cr.openInputStream(uri)) {
                if (is == null) return null;
                bmp = BitmapFactory.decodeStream(is, null, opts);
            }
            if (bmp == null) return null;

            int deg = rotationDeg;
            if (deg == 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                try (InputStream exifIn = cr.openInputStream(uri)) {
                    if (exifIn != null) {
                        android.media.ExifInterface exif = new android.media.ExifInterface(exifIn);
                        deg = exifRotationDeg(exif.getAttributeInt(
                                android.media.ExifInterface.TAG_ORIENTATION,
                                android.media.ExifInterface.ORIENTATION_NORMAL));
                    }
                } catch (Throwable ignored) {
                }
            }
            if (deg != 0) {
                Matrix m = new Matrix();
                m.postRotate(deg);
                Bitmap rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), m, true);
                if (rotated != bmp) bmp.recycle();
                bmp = rotated;
            }
            return bmp;
        } catch (Throwable t) {
            Log.w(TAG, "PausePointPhotos decodeUri failed: " + t.getMessage());
            return null;
        }
    }

    private static int exifRotationDeg(int orientation) {
        if (orientation == android.media.ExifInterface.ORIENTATION_ROTATE_90) return 90;
        if (orientation == android.media.ExifInterface.ORIENTATION_ROTATE_180) return 180;
        if (orientation == android.media.ExifInterface.ORIENTATION_ROTATE_270) return 270;
        return 0;
    }

    private static String extractSection(String text, String startMarker, String endMarker) {
        int s = text.indexOf(startMarker);
        if (s < 0) return "";
        int from = s + startMarker.length();
        if (endMarker == null) return text.substring(from);
        int e = text.indexOf(endMarker, from);
        return e < 0 ? text.substring(from) : text.substring(from, e);
    }

    private static Map<Integer, String> parseIdNameMap(String raw) {
        Map<Integer, String> map = new LinkedHashMap<>();
        for (Map<String, String> row : parseContentQueryRows(raw, PROJ_ID_NAME)) {
            int id = parsePositiveInt(row.get("_id"));
            String name = row.get("name");
            if (id > 0 && hasNonEmpty(name)) {
                map.put(id, name.trim());
            }
        }
        return map;
    }

    private static boolean hasNonEmpty(String s) {
        return s != null && !s.trim().isEmpty();
    }

    private static boolean isHidden(String hideVal) {
        return "1".equals(hideVal);
    }

    private static int parsePositiveInt(String val) {
        if (val == null) return 0;
        try {
            int v = Integer.parseInt(val.trim());
            return v > 0 ? v : 0;
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private static long parsePositiveLong(String val) {
        if (val == null) return 0L;
        try {
            long v = Long.parseLong(val.trim());
            return v > 0L ? v : 0L;
        } catch (NumberFormatException ignored) {
            return 0L;
        }
    }

    private static int parseOrientation(String val) {
        int v = parsePositiveInt(val);
        return (v == 90 || v == 180 || v == 270) ? v : 0;
    }

    public static int computeSampleSize(int width, int height, int maxDim) {
        int sample = 1;
        if (maxDim <= 0) return 1;
        while ((width / sample) > maxDim * 2 || (height / sample) > maxDim * 2) {
            sample *= 2;
        }
        return sample;
    }
}
