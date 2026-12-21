package ir.dualworkspace.app;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;

import org.json.JSONObject;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

final class VaultStore {
    private final Context context;
    VaultStore(Context context) { this.context = context.getApplicationContext(); }

    static final class Entry {
        final String space, id, name, mime;
        final File file;
        final long added, size;
        Entry(String space, String id, String name, String mime, File file, long added) {
            this.space=space; this.id=id; this.name=name; this.mime=mime; this.file=file; this.added=added; this.size=file.length();
        }
        boolean isMedia() { return mime.startsWith("image/") || mime.startsWith("video/"); }
        boolean isImage() { return mime.startsWith("image/"); }
    }

    private File root(String space) {
        if (!space.equals("cafe") && !space.equals("library")) throw new IllegalArgumentException("space");
        return new File(new File(context.getFilesDir(), "spaces"), space);
    }

    List<Entry> list(String space) {
        File[] dirs = root(space).listFiles();
        List<Entry> entries = new ArrayList<>();
        if (dirs == null) return entries;
        for (File dir : dirs) {
            if (!dir.isDirectory() || dir.getName().startsWith(".")) continue;
            try {
                JSONObject meta = new JSONObject(new String(Files.readAllBytes(new File(dir, "meta.json").toPath()), StandardCharsets.UTF_8));
                File payload = new File(dir, meta.getString("payload"));
                if (!payload.getCanonicalFile().getParentFile().equals(dir.getCanonicalFile()) || !payload.isFile()) continue;
                entries.add(new Entry(space, dir.getName(), meta.getString("name"),
                        meta.getString("mime"), payload, meta.getLong("added")));
            } catch (Exception ignored) { /* An incomplete or corrupt entry is not shown. */ }
        }
        entries.sort((a,b) -> Long.compare(b.added,a.added));
        return entries;
    }

    Entry find(String space, String id) {
        for (Entry entry : list(space)) if (entry.id.equals(id)) return entry;
        return null;
    }

    private String nameFor(ContentResolver resolver, Uri uri) {
        try (Cursor c = resolver.query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                String name=c.getString(0);
                if (name != null && !name.trim().isEmpty()) return name.trim();
            }
        } catch (Exception ignored) {}
        return "فایل";
    }

    String safeName(String name) {
        String s = name.replaceAll("[\\\\/\\p{Cntrl}]", "_").trim();
        if (s.equals(".") || s.equals("..") || s.isEmpty()) s = "file";
        // Keep the extension and avoid excessively long UTF-8 filesystem names.
        if (s.length() > 55) {
            int dot=s.lastIndexOf('.');
            String ext = dot>0 && s.length()-dot<=12 ? s.substring(dot) : "";
            s=s.substring(0, Math.min(s.length(), 43))+ext;
        }
        return s;
    }

    private String mimeFor(ContentResolver resolver, Uri uri, String name) {
        String type = resolver.getType(uri);
        if (type != null && !type.isEmpty() && !type.equals("application/octet-stream")) return type;
        int dot = name.lastIndexOf('.');
        if (dot >= 0) {
            String guessed = MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substring(dot+1).toLowerCase(Locale.ROOT));
            if (guessed != null) return guessed;
        }
        return "application/octet-stream";
    }

    private Entry save(String space, String name, String mime, InputStream source) throws Exception {
        File root = root(space);
        if (!root.isDirectory() && !root.mkdirs()) throw new IOException("Cannot create directory");
        String id = UUID.randomUUID().toString();
        File stage = new File(root, "."+id);
        File dest = new File(root,id);
        if (!stage.mkdir()) throw new IOException("Cannot create staging directory");
        String payloadName = safeName(name);
        if (payloadName.equalsIgnoreCase("meta.json")) payloadName = "file_meta.json";
        File payload = new File(stage,payloadName);
        try {
            try (OutputStream out = new BufferedOutputStream(new FileOutputStream(payload))) {
                copy(source,out);
            }
            long added = System.currentTimeMillis();
            JSONObject meta = new JSONObject();
            meta.put("name",name); meta.put("mime",mime); meta.put("payload",payloadName); meta.put("added",added);
            Files.write(new File(stage,"meta.json").toPath(),meta.toString().getBytes(StandardCharsets.UTF_8));
            if (!stage.renameTo(dest)) throw new IOException("Unable to finish import");
            return new Entry(space,id,name,mime,new File(dest,payloadName),added);
        } finally {
            if (stage.exists()) deleteTree(stage);
        }
    }

    Entry importUri(String space, Uri uri) throws Exception {
        if (!"content".equals(uri.getScheme())) throw new IOException("Only selected content URIs are supported");
        ContentResolver resolver=context.getContentResolver();
        String name=nameFor(resolver,uri);
        String mime=mimeFor(resolver,uri,name);
        try (InputStream in=resolver.openInputStream(uri)) {
            if (in==null) throw new IOException("File unavailable");
            return save(space,name,mime,in);
        }
    }

    Entry copyTo(Entry entry, String target) throws Exception {
        try (InputStream in=new BufferedInputStream(new FileInputStream(entry.file))) {
            return save(target,entry.name,entry.mime,in);
        }
    }

    Entry moveTo(Entry entry,String target) throws Exception {
        if(entry.space.equals(target))throw new IllegalArgumentException("Same workspace");
        Entry copied=copyTo(entry,target);
        if(!delete(entry))throw new IOException("Copy saved; source deletion incomplete");
        return copied;
    }

    static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[64*1024];
        int n;
        while ((n=in.read(buf))!=-1) if (n>0) out.write(buf,0,n);
        out.flush();
    }

    boolean delete(Entry entry) {
        return deleteTree(entry.file.getParentFile());
    }

    private static boolean deleteTree(File file) {
        File[] kids=file.listFiles();
        boolean ok=true;
        if (kids!=null) for (File child:kids) ok=deleteTree(child)&&ok;
        return (file.delete() || !file.exists()) && ok;
    }
}
