package dev.mccextensions.launcher;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.GZIPInputStream;

final class LevelData {
    private LevelData() {}

    static void validate(Path file) throws IOException {
        try (InputStream raw = Files.newInputStream(file);
             DataInputStream in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(raw)))) {
            if (in.readUnsignedByte() != 10) throw new IOException("Expected a compound in level.dat");
            in.readUTF();
            boolean found = false;
            int type;
            while ((type = in.readUnsignedByte()) != 0) {
                String name = in.readUTF();
                if ("Data".equals(name)) {
                    if (type != 10 || found || !compound(in, 1)) throw new IOException("Invalid level.dat Data");
                    found = true;
                } else {
                    payload(in, type, 1);
                }
            }
            if (!found || in.read() != -1) throw new IOException("Missing Data or trailing bytes in level.dat");
        }
    }

    private static boolean compound(DataInputStream in, int depth) throws IOException {
        boolean levelName = false;
        int type;
        while ((type = in.readUnsignedByte()) != 0) {
            if ("LevelName".equals(in.readUTF())) levelName = type == 8;
            payload(in, type, depth + 1);
        }
        return levelName;
    }

    private static int length(DataInputStream in) throws IOException {
        int count = in.readInt();
        if (count < 0) throw new IOException("Negative NBT length");
        return count;
    }

    private static void payload(DataInputStream in, int type, int depth) throws IOException {
        if (depth > 512) throw new IOException("Excessive NBT nesting");
        switch (type) {
            case 1: in.readByte(); break;
            case 2: in.readShort(); break;
            case 3: case 5: in.readInt(); break;
            case 4: case 6: in.readLong(); break;
            case 7: case 11: case 12:
                long bytes = (long) length(in) * (type == 7 ? 1 : type == 11 ? 4 : 8);
                while (bytes > 0) {
                    long skipped = in.skip(bytes);
                    if (skipped <= 0) throw new IOException("Truncated NBT array");
                    bytes -= skipped;
                }
                break;
            case 8: in.readUTF(); break;
            case 9:
                int item = in.readUnsignedByte();
                int count = length(in);
                if (item > 12 || (item == 0 && count > 0)) throw new IOException("Invalid NBT list");
                for (int i = 0; i < count; i++) payload(in, item, depth + 1);
                break;
            case 10: compound(in, depth); break;
            default: throw new IOException("Unknown NBT tag " + type);
        }
    }
}
