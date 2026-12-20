package ba.gt7.inzinjer;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/**
 * Dekodirani GT7 telemetrijski paket (format "A", 296 bajtova).
 * Raspored polja prema javnoj dokumentaciji zajednice (gt7telemetry / Nenkai).
 */
public final class GT7Packet {
    public static final int MAGIC = 0x47375330; // "0S7G"
    private static final byte[] KEY = new byte[32];
    static {
        byte[] k = "Simulator Interface Packet GT7 ver 0.0".getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(k, 0, KEY, 0, 32);
    }

    public float posX, posY, posZ;
    public float velX, velY, velZ;
    public float rpm;
    public float fuelLevel, fuelCapacity;
    public float speedMs;
    public float boost;
    public float oilPressure, waterTemp, oilTemp;
    public float tyreTempFL, tyreTempFR, tyreTempRL, tyreTempRR;
    public int packetId;
    public int lapCount, totalLaps;
    public int bestLapMs, lastLapMs;
    public int timeOfDayMs;
    public int preRacePosition, numCarsPreRace;
    public int minAlertRpm, maxAlertRpm;
    public int flags;
    public int currentGear, suggestedGear;
    public int throttle, brake; // 0..255
    public final float[] wheelRps = new float[4];
    public final float[] tyreRadius = new float[4];
    public int carCode;

    public boolean onTrack()    { return (flags & 1) != 0; }
    public boolean paused()     { return (flags & 2) != 0; }
    public boolean loading()    { return (flags & 4) != 0; }
    public boolean revLimiter() { return (flags & 32) != 0; }
    public boolean tcsActive()  { return (flags & 2048) != 0; }
    public boolean asmActive()  { return (flags & 1024) != 0; }
    public float speedKmh()     { return speedMs * 3.6f; }

    /** Dešifruje i parsira paket; vraća null ako nije validan GT7 paket. */
    public static GT7Packet decode(byte[] data, int length) {
        if (length < 0x128) return null;
        int iv1 = (data[0x40] & 0xff) | ((data[0x41] & 0xff) << 8) | ((data[0x42] & 0xff) << 16) | ((data[0x43] & 0xff) << 24);
        int iv2 = iv1 ^ 0xDEADBEAF;
        byte[] nonce = new byte[8];
        ByteBuffer.wrap(nonce).order(ByteOrder.LITTLE_ENDIAN).putInt(iv2).putInt(iv1);
        byte[] d = Salsa20.xor(data, length, KEY, nonce);
        ByteBuffer b = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN);
        if (b.getInt(0) != MAGIC) return null;

        GT7Packet p = new GT7Packet();
        p.posX = b.getFloat(0x04); p.posY = b.getFloat(0x08); p.posZ = b.getFloat(0x0C);
        p.velX = b.getFloat(0x10); p.velY = b.getFloat(0x14); p.velZ = b.getFloat(0x18);
        p.rpm = b.getFloat(0x3C);
        p.fuelLevel = b.getFloat(0x44); p.fuelCapacity = b.getFloat(0x48);
        p.speedMs = b.getFloat(0x4C);
        p.boost = b.getFloat(0x50) - 1f;
        p.oilPressure = b.getFloat(0x54); p.waterTemp = b.getFloat(0x58); p.oilTemp = b.getFloat(0x5C);
        p.tyreTempFL = b.getFloat(0x60); p.tyreTempFR = b.getFloat(0x64);
        p.tyreTempRL = b.getFloat(0x68); p.tyreTempRR = b.getFloat(0x6C);
        p.packetId = b.getInt(0x70);
        p.lapCount = b.getShort(0x74); p.totalLaps = b.getShort(0x76);
        p.bestLapMs = b.getInt(0x78); p.lastLapMs = b.getInt(0x7C);
        p.timeOfDayMs = b.getInt(0x80);
        p.preRacePosition = b.getShort(0x84); p.numCarsPreRace = b.getShort(0x86);
        p.minAlertRpm = b.getShort(0x88) & 0xffff; p.maxAlertRpm = b.getShort(0x8A) & 0xffff;
        p.flags = b.getShort(0x8E) & 0xffff;
        int g = d[0x90] & 0xff;
        p.currentGear = g & 0x0f; p.suggestedGear = g >> 4;
        p.throttle = d[0x91] & 0xff; p.brake = d[0x92] & 0xff;
        for (int i = 0; i < 4; i++) {
            p.wheelRps[i] = b.getFloat(0xA4 + i * 4);
            p.tyreRadius[i] = b.getFloat(0xB4 + i * 4);
        }
        p.carCode = b.getInt(0x124);
        return p;
    }

    /** Pomoćna metoda za testove: šifruje otvoreni paket istim postupkom kao GT7. */
    public static byte[] encryptForTest(byte[] plain) {
        int iv1 = (plain[0x40] & 0xff) | ((plain[0x41] & 0xff) << 8) | ((plain[0x42] & 0xff) << 16) | ((plain[0x43] & 0xff) << 24);
        byte[] nonce = new byte[8];
        ByteBuffer.wrap(nonce).order(ByteOrder.LITTLE_ENDIAN).putInt(iv1 ^ 0xDEADBEAF).putInt(iv1);
        byte[] enc = Salsa20.xor(plain, plain.length, KEY, nonce);
        System.arraycopy(plain, 0x40, enc, 0x40, 4); // IV ostaje nešifrovan
        return enc;
    }
}
