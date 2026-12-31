package nso.protocol;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.security.SecureRandom;

/**
 * Implements the exact J2ME dh.class / dn.class framing and rolling-XOR session cipher.
 *
 * Key rules verified from bytecode:
 * - Key exchange packet (cmd = -27) is sent unencrypted before encryption activates.
 * - Both sides transform the raw key bytes via: key[i + 1] ^= key[i].
 * - Client -> Server uses 2-byte length (unencrypted when cmd == -31).
 * - Server -> Client uses cmd == -32 prefix + 4-byte int length for payloads > 65535 bytes.
 */
public final class XorCodec {

    public static final byte CMD_BIG_PACKET = -32;
    public static final byte CMD_UNENCRYPTED_LEN_CLIENT = -31;
    public static final byte CMD_HANDSHAKE_KEY = -27;

    private static final SecureRandom RNG = new SecureRandom();

    private byte[] key;
    private int readIdx;
    private int writeIdx;
    private boolean encrypted;

    public boolean isEncrypted() {
        return encrypted;
    }

    /**
     * Generates a random session key, returning the raw bytes to send in cmd -27
     * before activating the transformed key locally.
     */
    public byte[] initServerSessionKey(int length) {
        byte[] raw = new byte[length];
        RNG.nextBytes(raw);
        activateFromRawKey(raw);
        return raw;
    }

    /**
     * Activates XOR cipher from the raw key payload carried in cmd -27.
     */
    public void activateFromRawKey(byte[] rawKey) {
        byte[] copy = rawKey.clone();
        for (int i = 0; i < copy.length - 1; i++) {
            copy[i + 1] = (byte) (copy[i + 1] ^ copy[i]);
        }
        this.key = copy;
        this.readIdx = 0;
        this.writeIdx = 0;
        this.encrypted = true;
    }

    private byte xorRead(byte b) {
        byte out = (byte) ((key[readIdx] & 0xFF) ^ (b & 0xFF));
        readIdx++;
        if (readIdx >= key.length) {
            readIdx = readIdx % key.length;
        }
        return out;
    }

    private byte xorWrite(byte b) {
        byte out = (byte) ((key[writeIdx] & 0xFF) ^ (b & 0xFF));
        writeIdx++;
        if (writeIdx >= key.length) {
            writeIdx = writeIdx % key.length;
        }
        return out;
    }

    /**
     * Reads one packet sent by the J2ME client (dh.b(ce) format).
     */
    public Packet readFromClient(DataInputStream in) throws IOException {
        byte cmd = in.readByte();
        if (encrypted) {
            cmd = xorRead(cmd);
        }

        int len;
        if (cmd != CMD_UNENCRYPTED_LEN_CLIENT && encrypted) {
            byte b1 = xorRead(in.readByte());
            byte b2 = xorRead(in.readByte());
            len = ((b1 & 0xFF) << 8) | (b2 & 0xFF);
        } else {
            len = in.readUnsignedShort();
        }

        byte[] data = new byte[len];
        in.readFully(data);
        if (encrypted) {
            for (int i = 0; i < data.length; i++) {
                data[i] = xorRead(data[i]);
            }
        }
        return new Packet(cmd, data);
    }

    /**
     * Reads one packet sent by the game server (dn.run() format, supporting cmd -32 big packets).
     */
    public Packet readFromServer(DataInputStream in) throws IOException {
        byte cmd = in.readByte();
        if (encrypted) {
            cmd = xorRead(cmd);
        }

        int len;
        if (cmd == CMD_BIG_PACKET) {
            cmd = in.readByte();
            if (encrypted) {
                cmd = xorRead(cmd);
            }
            byte b1 = encrypted ? xorRead(in.readByte()) : in.readByte();
            byte b2 = encrypted ? xorRead(in.readByte()) : in.readByte();
            byte b3 = encrypted ? xorRead(in.readByte()) : in.readByte();
            byte b4 = encrypted ? xorRead(in.readByte()) : in.readByte();
            len = ((b1 & 0xFF) << 24) | ((b2 & 0xFF) << 16) | ((b3 & 0xFF) << 8) | (b4 & 0xFF);
        } else if (encrypted) {
            byte b1 = xorRead(in.readByte());
            byte b2 = xorRead(in.readByte());
            len = ((b1 & 0xFF) << 8) | (b2 & 0xFF);
        } else {
            len = in.readUnsignedShort();
        }

        byte[] data = new byte[len];
        in.readFully(data);
        if (encrypted) {
            for (int i = 0; i < data.length; i++) {
                data[i] = xorRead(data[i]);
            }
        }
        return new Packet(cmd, data);
    }

    /**
     * Writes an unencrypted packet without flushing (used for handshake cmd -27 before activating cipher).
     */
    public synchronized void writeUnencryptedNoFlush(DataOutputStream out, Packet packet) throws IOException {
        byte[] data = packet.payload();
        out.writeByte(packet.cmd());
        out.writeShort(data.length);
        if (data.length > 0) {
            out.write(data);
        }
    }

    /**
     * Writes one packet to the J2ME client (dn.run() format).
     */
    public synchronized void writeToClient(DataOutputStream out, Packet packet) throws IOException {
        byte[] data = packet.payload();
        byte cmd = packet.cmd();
        if (data.length > 65535) {
            out.writeByte(encrypted ? xorWrite(CMD_BIG_PACKET) : CMD_BIG_PACKET);
            out.writeByte(encrypted ? xorWrite(cmd) : cmd);
            int len = data.length;
            byte b1 = (byte) (len >> 24);
            byte b2 = (byte) (len >> 16);
            byte b3 = (byte) (len >> 8);
            byte b4 = (byte) len;
            out.writeByte(encrypted ? xorWrite(b1) : b1);
            out.writeByte(encrypted ? xorWrite(b2) : b2);
            out.writeByte(encrypted ? xorWrite(b3) : b3);
            out.writeByte(encrypted ? xorWrite(b4) : b4);
        } else {
            out.writeByte(encrypted ? xorWrite(cmd) : cmd);
            int len = data.length;
            if (encrypted) {
                out.writeByte(xorWrite((byte) (len >> 8)));
                out.writeByte(xorWrite((byte) len));
            } else {
                out.writeShort(len);
            }
        }
        writePayload(out, data);
    }

    /**
     * Writes one packet from proxy to upstream server (dh.b(ce) format).
     */
    public synchronized void writeToServer(DataOutputStream out, Packet packet) throws IOException {
        byte[] data = packet.payload();
        byte cmd = packet.cmd();
        out.writeByte(encrypted ? xorWrite(cmd) : cmd);
        int len = data.length;
        if (cmd != CMD_UNENCRYPTED_LEN_CLIENT && encrypted) {
            out.writeByte(xorWrite((byte) (len >> 8)));
            out.writeByte(xorWrite((byte) len));
        } else {
            out.writeShort(len);
        }
        writePayload(out, data);
    }

    private void writePayload(DataOutputStream out, byte[] data) throws IOException {
        if (data.length > 0) {
            if (encrypted) {
                byte[] enc = new byte[data.length];
                for (int i = 0; i < data.length; i++) {
                    enc[i] = xorWrite(data[i]);
                }
                out.write(enc);
            } else {
                out.write(data);
            }
        }
        out.flush();
    }
}
