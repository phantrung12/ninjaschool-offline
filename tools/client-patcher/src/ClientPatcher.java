import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;

/**
 * Patches NinjaSchool_251.jar for isolated local play by rewriting server endpoints
 * in main/GameMidlet.class and dc.class and short-circuiting remote HTTP server-list lookups.
 */
public final class ClientPatcher {

    private static final String[] LEGACY_IPS = {
            "112.213.84.18",
            "112.213.84.83",
            "112.213.94.135",
            "112.213.94.161",
            "112.213.94.205",
            "27.0.12.11",
            "27.0.14.73",
            "52.221.222.194",
            "54.151.133.77",
            "54.255.61.194"
    };

    public static void main(String[] args) throws IOException {
        if (args.length < 2) {
            System.err.println("Usage: ClientPatcher <input.jar> <output.jar> [host] [port] [serverName]");
            System.exit(1);
        }

        Path inputJar = Path.of(args[0]);
        Path outputJar = Path.of(args[1]);
        String host = args.length >= 3 ? args[2] : "127.0.0.1";
        int port = args.length >= 4 ? Integer.parseInt(args[3]) : 14444;
        String serverName = args.length >= 5 ? args[4] : "Offline";

        patchJar(inputJar, outputJar, host, port, serverName);
        System.out.println("Patched JAR written to: " + outputJar.toAbsolutePath());
    }

    /**
     * Produces a patched copy of inputJar targeting the given local host and port.
     */
    public static void patchJar(Path inputJar, Path outputJar, String host, int port, String serverName)
            throws IOException {
        if (outputJar.getParent() != null) {
            Files.createDirectories(outputJar.getParent());
        }

        String serverEntry = serverName + ":" + host + ":" + port + ":0:0";
        Map<String, String> gameMidletReplacements = buildGameMidletReplacements(host, serverEntry);
        Map<String, String> dcReplacements = Map.of(
                "http://dd.ninjaschool.vn/app/index.php?for=event&do=resetpass", "http://" + host + "/",
                "http://ninjaschool.vn", "http://" + host + "/"
        );

        try (JarFile jar = new JarFile(inputJar.toFile());
             JarOutputStream out = new JarOutputStream(Files.newOutputStream(outputJar))) {

            // Write META-INF/MANIFEST.MF first so J2ME MIDlet loaders recognize the archive immediately.
            JarEntry manifestEntry = jar.getJarEntry("META-INF/MANIFEST.MF");
            if (manifestEntry != null) {
                writeEntry(jar, manifestEntry, out, null);
            }

            Enumeration<JarEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                String name = entry.getName();
                if ("META-INF/MANIFEST.MF".equals(name)) {
                    continue;
                }
                if ("main/GameMidlet.class".equals(name)) {
                    byte[] raw = readAll(jar, entry);
                    byte[] patched = patchClass(raw, gameMidletReplacements, "c", "(Ljava/lang/String;)Ljava/lang/String;");
                    writeEntry(jar, entry, out, patched);
                } else if ("dc.class".equals(name)) {
                    byte[] raw = readAll(jar, entry);
                    byte[] patched = patchClass(raw, dcReplacements, null, null);
                    writeEntry(jar, entry, out, patched);
                } else {
                    writeEntry(jar, entry, out, null);
                }
            }
        }
    }

    private static Map<String, String> buildGameMidletReplacements(String host, String serverEntry) {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("http://teamobi.com/srvips/NJVI.txt", "http://" + host + ":1/NJVI.txt");
        map.put("http://teamobi.com/srvips/NJEN.txt", "http://" + host + ":1/NJEN.txt");
        map.put("NJlink", "NJlink_off");
        for (String ip : LEGACY_IPS) {
            map.put(ip, host);
        }
        map.put("Tekkan(New):nj9.teamobi.com:14445:0:0,Fukiya:nj5.teamobi.com:14444:3:0,Sensha:27.0.14.122:14444:0:0,Tone:nj5.teamobi.com:14444:0:0,Bokken:nj1.teamobi.com:14444:0:0,Shuriken:nj2.teamobi.com:14444:0:0,Tessen:nj2.teamobi.com:14444:1:0,Kunai:nj4.teamobi.com:14444:0:0,Katana:nj3.teamobi.com:14444:0:0,Sanzu:nj5.teamobi.com:14444:1:0,Hirosaki:nj6.teamobi.com:14444:0:1,Haruna (NEW):nj8.teamobi.com:14444:0:1", serverEntry);
        map.put("Tone:nj5.teamobi.com:14444:0:0,Bokken:nj1.teamobi.com:14444:0:0,Shuriken:nj2.teamobi.com:14444:0:0,Tessen:nj2.teamobi.com:14444:1:0,Kunai:nj4.teamobi.com:14444:0:0,Katana:nj3.teamobi.com:14444:0:0,Global-1:nj6.teamobi.com:14444:0:1", serverEntry);
        return map;
    }

    private static byte[] readAll(JarFile jar, JarEntry entry) throws IOException {
        try (var in = jar.getInputStream(entry)) {
            return in.readAllBytes();
        }
    }

    private static void writeEntry(JarFile jar, JarEntry src, JarOutputStream out, byte[] overrideBytes)
            throws IOException {
        JarEntry dst = new JarEntry(src.getName());
        if (src.getTime() > 0) {
            dst.setTime(src.getTime());
        }
        out.putNextEntry(dst);
        if (overrideBytes != null) {
            out.write(overrideBytes);
        } else if (!src.isDirectory()) {
            try (var in = jar.getInputStream(src)) {
                in.transferTo(out);
            }
        }
        out.closeEntry();
    }

    /**
     * Rewrites selected CONSTANT_Utf8 entries and optionally replaces the Code attribute of one static method
     * so it immediately returns an empty String ("").
     */
    static byte[] patchClass(
            byte[] classBytes,
            Map<String, String> utf8Replacements,
            String stubEmptyStringMethodName,
            String stubEmptyStringMethodDesc
    ) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(classBytes));
        ByteArrayOutputStream outBuf = new ByteArrayOutputStream(classBytes.length);
        DataOutputStream out = new DataOutputStream(outBuf);

        int magic = in.readInt();
        if (magic != 0xCAFEBABE) {
            throw new IOException("Invalid class magic: 0x" + Integer.toHexString(magic));
        }
        out.writeInt(magic);
        out.writeShort(in.readUnsignedShort()); // minor
        out.writeShort(in.readUnsignedShort()); // major

        int cpCount = in.readUnsignedShort();
        out.writeShort(cpCount);

        List<CpEntry> cp = new ArrayList<>(cpCount);
        cp.add(null); // 1-indexed constant pool

        for (int i = 1; i < cpCount; i++) {
            int tag = in.readUnsignedByte();
            CpEntry entry = readCpEntry(in, tag);
            cp.add(entry);
            if (tag == 5 || tag == 6) {
                cp.add(null);
                i++;
            }
        }

        int emptyStringCpIndex = -1;
        for (int i = 1; i < cp.size(); i++) {
            CpEntry entry = cp.get(i);
            if (entry != null && entry.tag == 1) {
                String original = decodeModifiedUtf8(entry.bytes);
                String replacement = utf8Replacements.get(original);
                if (replacement != null) {
                    entry.bytes = replacement.getBytes(StandardCharsets.UTF_8);
                }
            }
        }

        for (int i = 1; i < cp.size(); i++) {
            CpEntry entry = cp.get(i);
            if (entry != null && entry.tag == 8) {
                CpEntry utf8 = cp.get(entry.refIndex);
                if (utf8 != null && utf8.bytes.length == 0) {
                    emptyStringCpIndex = i;
                    break;
                }
            }
        }

        for (int i = 1; i < cp.size(); i++) {
            CpEntry entry = cp.get(i);
            if (entry != null) {
                entry.write(out);
            }
        }

        if (stubEmptyStringMethodName == null) {
            in.transferTo(out);
            out.flush();
            return outBuf.toByteArray();
        }

        if (emptyStringCpIndex <= 0) {
            throw new IOException("No empty String constant found in constant pool");
        }

        // access_flags, this_class, super_class
        out.writeShort(in.readUnsignedShort());
        out.writeShort(in.readUnsignedShort());
        out.writeShort(in.readUnsignedShort());

        int interfacesCount = in.readUnsignedShort();
        out.writeShort(interfacesCount);
        for (int i = 0; i < interfacesCount; i++) {
            out.writeShort(in.readUnsignedShort());
        }

        copyMembers(in, out, cp, null, null, -1); // fields

        // methods
        copyMembers(in, out, cp, stubEmptyStringMethodName, stubEmptyStringMethodDesc, emptyStringCpIndex);

        // class attributes
        copyAttributes(in, out, cp, false, -1);

        out.flush();
        return outBuf.toByteArray();
    }

    private static void copyMembers(
            DataInputStream in,
            DataOutputStream out,
            List<CpEntry> cp,
            String targetMethodName,
            String targetMethodDesc,
            int emptyStringCpIndex
    ) throws IOException {
        int count = in.readUnsignedShort();
        out.writeShort(count);
        for (int i = 0; i < count; i++) {
            int accessFlags = in.readUnsignedShort();
            int nameIndex = in.readUnsignedShort();
            int descIndex = in.readUnsignedShort();
            out.writeShort(accessFlags);
            out.writeShort(nameIndex);
            out.writeShort(descIndex);

            String name = decodeModifiedUtf8(cp.get(nameIndex).bytes);
            String desc = decodeModifiedUtf8(cp.get(descIndex).bytes);
            boolean shouldStub = targetMethodName != null
                    && targetMethodName.equals(name)
                    && targetMethodDesc.equals(desc);

            copyAttributes(in, out, cp, shouldStub, emptyStringCpIndex);
        }
    }

    private static void copyAttributes(
            DataInputStream in,
            DataOutputStream out,
            List<CpEntry> cp,
            boolean stubCodeAttr,
            int emptyStringCpIndex
    ) throws IOException {
        int attrCount = in.readUnsignedShort();
        out.writeShort(attrCount);
        for (int i = 0; i < attrCount; i++) {
            int attrNameIndex = in.readUnsignedShort();
            int attrLength = in.readInt();
            byte[] payload = in.readNBytes(attrLength);
            String attrName = decodeModifiedUtf8(cp.get(attrNameIndex).bytes);
            if (stubCodeAttr && "Code".equals(attrName)) {
                byte[] stubCode = buildReturnEmptyStringCodeAttr(emptyStringCpIndex);
                out.writeShort(attrNameIndex);
                out.writeInt(stubCode.length);
                out.write(stubCode);
            } else {
                out.writeShort(attrNameIndex);
                out.writeInt(attrLength);
                out.write(payload);
            }
        }
    }

    private static byte[] buildReturnEmptyStringCodeAttr(int emptyStringCpIndex) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(buf);
        out.writeShort(1); // max_stack
        out.writeShort(1); // max_locals (single String parameter)
        if (emptyStringCpIndex <= 255) {
            out.writeInt(3); // code_length
            out.writeByte(0x12); // ldc
            out.writeByte(emptyStringCpIndex);
            out.writeByte(0xB0); // areturn
        } else {
            out.writeInt(4);
            out.writeByte(0x13); // ldc_w
            out.writeShort(emptyStringCpIndex);
            out.writeByte(0xB0); // areturn
        }
        out.writeShort(0); // exception_table_length
        out.writeShort(0); // attributes_count (e.g. LineNumberTable/StackMapTable not needed for CLDC 1.0)
        out.flush();
        return buf.toByteArray();
    }

    private static CpEntry readCpEntry(DataInputStream in, int tag) throws IOException {
        return switch (tag) {
            case 1 -> {
                int len = in.readUnsignedShort();
                byte[] bytes = in.readNBytes(len);
                yield CpEntry.utf8(bytes);
            }
            case 3, 4 -> CpEntry.raw(tag, in.readNBytes(4));
            case 5, 6 -> CpEntry.raw(tag, in.readNBytes(8));
            case 7, 8, 16, 19, 20 -> CpEntry.ref(tag, in.readUnsignedShort());
            case 9, 10, 11, 12, 17, 18 -> CpEntry.raw(tag, in.readNBytes(4));
            case 15 -> CpEntry.raw(tag, in.readNBytes(3));
            default -> throw new IOException("Unsupported constant pool tag: " + tag);
        };
    }

    private static String decodeModifiedUtf8(byte[] bytes) throws IOException {
        ByteArrayOutputStream framed = new ByteArrayOutputStream(bytes.length + 2);
        DataOutputStream dos = new DataOutputStream(framed);
        dos.writeShort(bytes.length);
        dos.write(bytes);
        return new DataInputStream(new ByteArrayInputStream(framed.toByteArray())).readUTF();
    }

    private static final class CpEntry {
        final int tag;
        byte[] bytes;
        int refIndex;

        private CpEntry(int tag, byte[] bytes, int refIndex) {
            this.tag = tag;
            this.bytes = bytes;
            this.refIndex = refIndex;
        }

        static CpEntry utf8(byte[] bytes) {
            return new CpEntry(1, bytes, -1);
        }

        static CpEntry ref(int tag, int refIndex) {
            return new CpEntry(tag, null, refIndex);
        }

        static CpEntry raw(int tag, byte[] bytes) {
            return new CpEntry(tag, bytes, -1);
        }

        void write(DataOutputStream out) throws IOException {
            out.writeByte(tag);
            if (tag == 1) {
                out.writeShort(bytes.length);
                out.write(bytes);
            } else if (refIndex >= 0) {
                out.writeShort(refIndex);
            } else {
                out.write(bytes);
            }
        }
    }
}
