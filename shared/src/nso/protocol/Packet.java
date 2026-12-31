package nso.protocol;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

/**
 * Represents a single J2ME NSO wire message (command byte + binary payload).
 */
public final class Packet {

    private final byte cmd;
    private final byte[] payload;

    public Packet(byte cmd, byte[] payload) {
        this.cmd = cmd;
        this.payload = payload != null ? payload : new byte[0];
    }

    public byte cmd() {
        return cmd;
    }

    public byte[] payload() {
        return payload;
    }

    public DataInputStream reader() {
        return new DataInputStream(new ByteArrayInputStream(payload));
    }

    public static Builder builder(int cmd) {
        return new Builder((byte) cmd);
    }

    /**
     * Builds a Packet using Java DataOutputStream primitives (big-endian + modified UTF-8).
     */
    public static final class Builder {
        private final byte cmd;
        private final ByteArrayOutputStream baos = new ByteArrayOutputStream();
        private final DataOutputStream dos = new DataOutputStream(baos);

        private Builder(byte cmd) {
            this.cmd = cmd;
        }

        public Builder writeByte(int v) throws IOException {
            dos.writeByte(v);
            return this;
        }

        public Builder writeBoolean(boolean v) throws IOException {
            dos.writeBoolean(v);
            return this;
        }

        public Builder writeShort(int v) throws IOException {
            dos.writeShort(v);
            return this;
        }

        public Builder writeInt(int v) throws IOException {
            dos.writeInt(v);
            return this;
        }

        public Builder writeLong(long v) throws IOException {
            dos.writeLong(v);
            return this;
        }

        public Builder writeUTF(String s) throws IOException {
            dos.writeUTF(s != null ? s : "");
            return this;
        }

        public Builder writeBytes(byte[] bytes) throws IOException {
            if (bytes != null && bytes.length > 0) {
                dos.write(bytes);
            }
            return this;
        }

        public Packet build() throws IOException {
            dos.flush();
            return new Packet(cmd, baos.toByteArray());
        }
    }
}
