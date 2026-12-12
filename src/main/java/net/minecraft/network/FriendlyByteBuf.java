package net.minecraft.network;

import net.minecraft.resources.ResourceLocation;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public class FriendlyByteBuf {

    private byte[] buffer;
    private int readerIndex;
    private int writerIndex;

    public FriendlyByteBuf() {
        this(256);
    }

    public FriendlyByteBuf(int initialCapacity) {
        this.buffer = new byte[Math.max(16, initialCapacity)];
    }

    public FriendlyByteBuf(byte[] source) {
        this.buffer = Arrays.copyOf(source, source.length);
        this.writerIndex = source.length;
    }

    private void ensureWritable(int additional) {
        int needed = writerIndex + additional;
        if (needed <= buffer.length) {
            return;
        }
        int nextCap = Math.max(needed, buffer.length << 1);
        buffer = Arrays.copyOf(buffer, nextCap);
    }

    private void ensureReadable(int needed) {
        if (readerIndex + needed > writerIndex) {
            throw new IndexOutOfBoundsException(
                    "Need " + needed + " bytes at readerIndex " + readerIndex + ", writerIndex " + writerIndex);
        }
    }

    public FriendlyByteBuf writeByte(int value) {
        ensureWritable(1);
        buffer[writerIndex++] = (byte) value;
        return this;
    }

    public byte readByte() {
        ensureReadable(1);
        return buffer[readerIndex++];
    }

    public FriendlyByteBuf writeBoolean(boolean value) {
        return writeByte(value ? 1 : 0);
    }

    public boolean readBoolean() {
        return readByte() != 0;
    }

    public FriendlyByteBuf writeShort(int value) {
        ensureWritable(2);
        buffer[writerIndex++] = (byte) (value >>> 8);
        buffer[writerIndex++] = (byte) value;
        return this;
    }

    public short readShort() {
        ensureReadable(2);
        int b1 = buffer[readerIndex++] & 0xFF;
        int b2 = buffer[readerIndex++] & 0xFF;
        return (short) ((b1 << 8) | b2);
    }

    public FriendlyByteBuf writeInt(int value) {
        ensureWritable(4);
        buffer[writerIndex++] = (byte) (value >>> 24);
        buffer[writerIndex++] = (byte) (value >>> 16);
        buffer[writerIndex++] = (byte) (value >>> 8);
        buffer[writerIndex++] = (byte) value;
        return this;
    }

    public int readInt() {
        ensureReadable(4);
        int b1 = buffer[readerIndex++] & 0xFF;
        int b2 = buffer[readerIndex++] & 0xFF;
        int b3 = buffer[readerIndex++] & 0xFF;
        int b4 = buffer[readerIndex++] & 0xFF;
        return (b1 << 24) | (b2 << 16) | (b3 << 8) | b4;
    }

    public FriendlyByteBuf writeLong(long value) {
        ensureWritable(8);
        for (int shift = 56; shift >= 0; shift -= 8) {
            buffer[writerIndex++] = (byte) (value >>> shift);
        }
        return this;
    }

    public long readLong() {
        ensureReadable(8);
        long result = 0L;
        for (int i = 0; i < 8; i++) {
            result = (result << 8) | (buffer[readerIndex++] & 0xFFL);
        }
        return result;
    }

    public FriendlyByteBuf writeFloat(float value) {
        return writeInt(Float.floatToIntBits(value));
    }

    public float readFloat() {
        return Float.intBitsToFloat(readInt());
    }

    public FriendlyByteBuf writeDouble(double value) {
        return writeLong(Double.doubleToLongBits(value));
    }

    public double readDouble() {
        return Double.longBitsToDouble(readLong());
    }

    public FriendlyByteBuf writeVarInt(int value) {
        int v = value;
        while ((v & ~0x7F) != 0) {
            writeByte((v & 0x7F) | 0x80);
            v >>>= 7;
        }
        writeByte(v);
        return this;
    }

    public int readVarInt() {
        int value = 0;
        int shift = 0;
        byte b;
        do {
            b = readByte();
            value |= (b & 0x7F) << shift;
            shift += 7;
            if (shift > 35) {
                throw new IllegalArgumentException("VarInt too big");
            }
        } while ((b & 0x80) != 0);
        return value;
    }

    public FriendlyByteBuf writeByteArray(byte[] bytes) {
        writeVarInt(bytes.length);
        ensureWritable(bytes.length);
        System.arraycopy(bytes, 0, buffer, writerIndex, bytes.length);
        writerIndex += bytes.length;
        return this;
    }

    public byte[] readByteArray() {
        int len = readVarInt();
        if (len < 0) {
            throw new IllegalArgumentException("Negative byte array length: " + len);
        }
        ensureReadable(len);
        byte[] out = Arrays.copyOfRange(buffer, readerIndex, readerIndex + len);
        readerIndex += len;
        return out;
    }

    public FriendlyByteBuf writeUtf(String text) {
        byte[] encoded = text.getBytes(StandardCharsets.UTF_8);
        return writeByteArray(encoded);
    }

    public String readUtf() {
        return new String(readByteArray(), StandardCharsets.UTF_8);
    }

    public FriendlyByteBuf writeResourceLocation(ResourceLocation location) {
        return writeUtf(location.toString());
    }

    public ResourceLocation readResourceLocation() {
        return ResourceLocation.parse(readUtf());
    }

    public int readableBytes() {
        return writerIndex - readerIndex;
    }

    public byte[] toByteArray() {
        return Arrays.copyOfRange(buffer, readerIndex, writerIndex);
    }

    public FriendlyByteBuf copy() {
        return new FriendlyByteBuf(Arrays.copyOfRange(buffer, readerIndex, writerIndex));
    }

    public void resetReaderIndex() {
        this.readerIndex = 0;
    }
}
