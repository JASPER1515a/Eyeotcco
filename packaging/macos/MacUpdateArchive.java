import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.*;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Validate the ordinary ZIP format used by the signed Eyeotcco releases before extraction. */
final class MacUpdateArchive {
    private static final long MAX_DOWNLOAD = 512L << 20;
    private static final long MAX_MEMBER = 512L << 20;
    private static final long MAX_EXPANDED = 1536L << 20;
    private static final int DIR = 0040000, FILE = 0100000, LINK = 0120000;

    private record Member(String name, int type, long offset, long end, long size, long crc) {}
    private record Node(String path, int type) {}

    static String validate(Path archive) throws IOException {
        List<Member> members = directory(archive);
        Map<String, Node> nodes = new HashMap<>();
        Set<String> explicitlyListed = new HashSet<>();
        Set<String> bundles = new HashSet<>();
        Map<String, String> links = new HashMap<>();
        byte[] buffer = new byte[65536];
        try (ZipFile zip = new ZipFile(archive.toFile(), StandardCharsets.UTF_8)) {
            for (Member member : members) {
                String name = member.name;
                String path = name.endsWith("/") ? name.substring(0, name.length() - 1) : name;
                String[] parts = path.split("/", -1);
                require(parts.length <= 48 && explicitlyListed.add(key(path)), "Repeated or too deep ZIP entry");
                String prefix = "";
                for (int i = 0; i < parts.length; i++) {
                    String part = parts[i];
                    checkPart(part);
                    prefix = prefix.isEmpty() ? part : prefix + "/" + part;
                    int type = i == parts.length - 1 ? member.type : DIR;
                    Node prior = nodes.putIfAbsent(key(prefix), new Node(prefix, type));
                    require(prior == null || (prior.type == type && prior.path.equals(prefix)),
                            "File, link or case collision in ZIP");
                    if (part.equals("Eyeotcco.app") && !parts[0].equals("__MACOSX")) {
                        require(i <= 1 && type == DIR, "Unexpected app location");
                        bundles.add(prefix);
                    }
                }
                ZipEntry entry = zip.getEntry(name);
                require(entry != null && entry.getSize() == member.size, "ZIP metadata mismatch");
                // Independently count actual output: a forged central size cannot bypass the limit.
                try (InputStream in = zip.getInputStream(entry)) {
                    CRC32 checksum = new CRC32();
                    long count = 0;
                    if (member.type == LINK) {
                        require(member.size > 0 && member.size <= 4096, "Invalid symlink size");
                        byte[] target = in.readNBytes((int)member.size + 1);
                        count = target.length;
                        checksum.update(target);
                        links.put(path, utf8(target));
                    } else {
                        for (int read; (read = in.read(buffer)) != -1;) {
                            count += read;
                            require(count <= member.size, "ZIP output exceeds declared size");
                            checksum.update(buffer, 0, read);
                        }
                    }
                    require(count == member.size && checksum.getValue() == member.crc, "Damaged ZIP payload");
                }
            }
        }
        require(bundles.size() == 1, "ZIP needs exactly one Eyeotcco.app");
        String app = bundles.iterator().next();
        for (String rel : List.of("Contents/Info.plist", "Contents/MacOS/Eyeotcco")) {
            Node node = nodes.get(key(app + "/" + rel));
            require(node != null && node.type == FILE, "Missing app file");
        }
        for (Map.Entry<String,String> link : links.entrySet()) {
            String path = link.getKey();
            require(path.startsWith(app + "/"), "Symlink outside app");
            String current = path.substring(0, path.lastIndexOf('/'));
            for (String part : link.getValue().split("/", -1)) {
                Node parent = nodes.get(key(current));
                require(parent != null && parent.type == DIR, "Symlink traverses a non-directory");
                if (part.equals("..")) {
                    require(!current.equals(app), "Symlink escapes app");
                    current = current.substring(0, current.lastIndexOf('/'));
                } else if (!part.equals(".")) {
                    checkPart(part);
                    current += "/" + part;
                }
            }
            Node dest = nodes.get(key(current));
            require(dest != null && dest.type != LINK, "Dangling or chained symlink");
        }
        // ditto may emit __MACOSX sidecars. Never allow them to target symlinks.
        for (Node node : nodes.values()) {
            if (node.type == DIR) continue;
            String[] parts = node.path.split("/");
            String last = parts[parts.length - 1];
            if (parts[0].equalsIgnoreCase("__MACOSX") || last.startsWith("._")) {
                require(parts[0].equals("__MACOSX") && parts.length >= 2 &&
                        last.startsWith("._") && last.length() > 2 && node.type == FILE, "Invalid AppleDouble entry");
                parts[parts.length - 1] = last.substring(2);
                String owner = String.join("/", Arrays.copyOfRange(parts, 1, parts.length));
                Node target = nodes.get(key(owner));
                require(target != null && target.type != LINK, "Orphan or symlink AppleDouble entry");
            }
        }
        return app;
    }

    private static List<Member> directory(Path path) throws IOException {
        try (RandomAccessFile file = new RandomAccessFile(path.toFile(), "r")) {
            long length = file.length();
            require(length >= 22 && length <= MAX_DOWNLOAD, "ZIP size out of range");
            ByteBuffer tail = bytes(file, length - 22, 22);
            require(tail.getInt(0) == 0x06054b50 && u16(tail, 20) == 0 && u16(tail,4) == 0 &&
                    u16(tail,6) == 0 && u16(tail,8) == u16(tail,10), "Unsupported ZIP footer");
            int count = u16(tail,10);
            long start = u32(tail,16), size = u32(tail,12);
            require(count > 0 && count <= 20000 && size <= 16L << 20 &&
                    start + size == length - 22, "Invalid ZIP directory");
            ByteBuffer central = bytes(file, start, (int)size);
            List<Member> members = new ArrayList<>();
            long expanded = 0;
            for (int i = 0; i < count; i++) {
                int p = central.position();
                require(central.remaining() >= 46 && central.getInt(p) == 0x02014b50, "Invalid ZIP member");
                int flags = u16(central,p+8), method = u16(central,p+10);
                long compressed = u32(central,p+20), unpacked = u32(central,p+24), crc = u32(central,p+16);
                int n = u16(central,p+28), extra = u16(central,p+30), comment = u16(central,p+32);
                require(n > 0 && n <= 4096 && 46+n+extra+comment <= central.remaining() &&
                        u16(central,p+34) == 0 && (flags & ~0x080e) == 0 && (method == 0 || method == 8),
                        "Unsupported ZIP member encoding");
                require(unpacked <= MAX_MEMBER && (expanded += unpacked) <= MAX_EXPANDED, "ZIP too large when expanded");
                byte[] encoded = Arrays.copyOfRange(central.array(),p+46,p+46+n);
                String name = utf8(encoded);
                extras(central, p+46+n, extra);
                int mode = central.getInt(p+38) >>> 16, type = mode & 0170000;
                if (type == 0) type = name.endsWith("/") ? DIR : FILE;
                require((mode & 07000) == 0 && (type == DIR || type == FILE || type == LINK) &&
                        (type == DIR) == name.endsWith("/") && (type != DIR || unpacked == 0), "Unsafe ZIP file type or mode");
                long offset = u32(central,p+42);
                require(offset + 30 <= start, "Invalid ZIP offset");
                ByteBuffer local = bytes(file, offset, 30);
                int localExtra = u16(local,28);
                require(local.getInt(0) == 0x04034b50 && u16(local,6) == flags && u16(local,8) == method &&
                        u16(local,26) == n, "Local ZIP header mismatch");
                long end = offset + 30L + n + localExtra + compressed;
                require(end <= start, "ZIP member extends into directory");
                ByteBuffer details = bytes(file, offset+30, n+localExtra);
                require(Arrays.equals(encoded,0,n,details.array(),0,n), "ZIP member name mismatch");
                extras(details,n,localExtra);
                if ((flags & 8) == 0) {
                    require(u32(local,14)==crc && u32(local,18)==compressed && u32(local,22)==unpacked, "Local ZIP size mismatch");
                } else {
                    ByteBuffer desc = bytes(file, end, 16);
                    int skip = desc.getInt(0) == 0x08074b50 ? 4 : 0;
                    require(u32(desc,skip)==crc && u32(desc,skip+4)==compressed && u32(desc,skip+8)==unpacked,
                            "ZIP descriptor mismatch");
                    end += skip + 12;
                }
                members.add(new Member(name, type, offset, end, unpacked, crc));
                central.position(p+46+n+extra+comment);
            }
            require(!central.hasRemaining(), "Trailing ZIP directory records");
            members.sort(Comparator.comparingLong(Member::offset));
            long expected = 0;
            for (Member member : members) {
                require(member.offset == expected, "Hidden or overlapping ZIP records");
                expected = member.end;
            }
            require(expected == start, "Trailing ZIP records");
            return members;
        }
    }

    private static void extras(ByteBuffer data, int pos, int size) throws IOException {
        int end = pos + size;
        while (pos < end) {
            require(end-pos >= 4, "Broken ZIP extra field");
            int id = u16(data,pos), length = u16(data,pos+2);
            // Time and UID/GID metadata only. Alternate path/link and ZIP64 fields are unsupported.
            require(Set.of(0x5455,0x5855,0x7855,0x7875,0x000a).contains(id) && length <= end-pos-4,
                    "Unsupported ZIP extra field");
            pos += 4 + length;
        }
    }

    private static ByteBuffer bytes(RandomAccessFile file, long offset, int size) throws IOException {
        byte[] out = new byte[size];
        file.seek(offset);
        file.readFully(out);
        return ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN);
    }
    private static int u16(ByteBuffer buf, int pos) { return Short.toUnsignedInt(buf.getShort(pos)); }
    private static long u32(ByteBuffer buf, int pos) { return Integer.toUnsignedLong(buf.getInt(pos)); }
    private static String utf8(byte[] bytes) throws IOException {
        return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
    }
    private static String key(String path) {
        return Normalizer.normalize(path.toUpperCase(Locale.ROOT).toLowerCase(Locale.ROOT), Normalizer.Form.NFC);
    }
    private static void checkPart(String part) throws IOException {
        require(!part.isEmpty() && !part.equals(".") && !part.equals("..") && part.indexOf(':') < 0 &&
                part.indexOf('\\') < 0 && part.chars().noneMatch(Character::isISOControl), "Unsafe ZIP path");
    }
    private static void require(boolean condition, String message) throws IOException {
        if (!condition) throw new IOException(message);
    }
}
