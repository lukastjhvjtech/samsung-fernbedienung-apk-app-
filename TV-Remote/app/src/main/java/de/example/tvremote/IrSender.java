package de.example.tvremote;

import android.content.Context;
import android.hardware.ConsumerIrManager;
import android.os.Build;
import android.util.SparseArray;

/**
 * Infrarot-Sender über ConsumerIrManager.
 * Enthält NEC-Codes für Samsung-TVs (32-bit NEC, Carrier 38 kHz).
 * Hinweis: Das Galaxy S20 FE 5G hat keinen IR-Sender – dieser Pfad
 * funktioniert nur auf Geräten mit IR-Blaster (z.B. ältere Galaxy S/Note).
 */
public class IrSender {

    private final ConsumerIrManager ir;

    // Samsung TV NEC-Adressen (High<<8 | Low) = 0x0702 / dezimal 1794
    private static final int ADDR = 0x0702;

    public IrSender(Context ctx) {
        ir = (ConsumerIrManager) ctx.getApplicationContext()
                .getSystemService(Context.CONSUMER_IR_SERVICE);
    }

    public boolean hasIr() {
        return ir != null && ir.hasIrEmitter();
    }

    /** Sendet einen 32-Bit-NEC-Code (Command + invertierter Command). */
    public void sendNec(int command) {
        if (!hasIr()) return;
        int data = (ADDR << 16) | ((command & 0xFF) << 8) | (((~command) & 0xFF));
        int[] pattern = necPattern(data);
        ir.transmit(38000, pattern);
    }

    /** NEC-Profil: 9ms Mark, 4.5ms Space, '1' = 562/1687, '0' = 562/562 (µs). */
    private static int[] necPattern(int data) {
        java.util.List<Integer> p = new java.util.ArrayList<>();
        p.add(9000);  // AGC Mark
        p.add(4500);  // AGC Space
        for (int i = 31; i >= 0; i--) {
            p.add(562); // Mark
            p.add(((data >> i) & 1) == 1 ? 1687 : 562); // Space
        }
        p.add(562); // Stop-Bit
        int[] out = new int[p.size()];
        for (int i = 0; i < out.length; i++) out[i] = p.get(i);
        return out;
    }

    // ---- Gängige Samsung-TV-Codes (Befehlsbyte) ----
    public static final int KEY_POWER      = 0x02; // Standby/Power
    public static final int KEY_VOL_UP     = 0x07;
    public static final int KEY_VOL_DOWN   = 0x0B;
    public static final int KEY_CH_UP      = 0x12;
    public static final int KEY_CH_DOWN    = 0x1F;
    public static final int KEY_MUTE       = 0x0F;
    public static final int KEY_MENU       = 0x1A;
    public static final int KEY_SOURCE     = 0x01;
    public static final int KEY_GUIDE      = 0x2E;
    public static final int KEY_INFO       = 0x20;
    public static final int KEY_ENTER      = 0x1C;
    public static final int KEY_UP         = 0x60;
    public static final int KEY_DOWN       = 0x61;
    public static final int KEY_LEFT       = 0x22;
    public static final int KEY_RIGHT      = 0x21;
    public static final int KEY_BACK       = 0x2D;
    public static final int KEY_EXIT       = 0x2D;
    public static final int KEY_HOME       = 0x39;
    public static final int KEY_RETURN     = 0x2E;
    public static final int KEY_TOOLS      = 0x36;
    public static final int KEY_CH_LIST    = 0x30;

    public static int digitKey(int n) {
        // Ziffern 0-9 bei Samsung NEC
        int[] map = {0x11, 0x12, 0x13, 0x14, 0x15, 0x16, 0x17, 0x18, 0x19, 0x10};
        return map[n];
    }
}
