package com.welt.launcher.vehicle;

import com.welt.launcher.Lang;

/** Only conversions supported by this project's stock-code or cluster evidence. */
public final class TelemetryCodec {
    public static final double DEFAULT_SPEED_DISPLAY_FACTOR = 90.0 / 87.0;
    public static final double V2_DEFAULT_SPEED_DISPLAY_FACTOR = 1.058;
    public static final double MIN_SPEED_DISPLAY_FACTOR = 0.8;
    public static final double MAX_SPEED_DISPLAY_FACTOR = 1.2;
    private TelemetryCodec() { }

    public static Boolean bool(Integer raw) {
        return raw == null || (raw != 0 && raw != 1) ? null : raw == 1;
    }

    public static Boolean seatHeating(Integer raw) {
        // The MCU receive paths update both seat caches only with 0 or 3.
        return raw == null || (raw != 0 && raw != 3) ? null : raw == 3;
    }

    public static String seatHeatLabel(Boolean heating) {
        return heating == null ? Lang.t("Нет данных") : heating ? Lang.t("Включён") : Lang.t("Выключен");
    }

    public static Double soc(Integer raw) {
        return raw == null || raw < 0 || raw > 1000 ? null : raw / 10.0;
    }

    public static Double speed(Integer raw) {
        if (raw == null || raw < 0 || raw == 65535) return null;
        double speed = raw * 0.05625;
        return speed > 300 ? null : speed;
    }

    public static boolean validSpeedDisplayFactor(double factor) {
        return !Double.isNaN(factor) && !Double.isInfinite(factor)
                && factor >= MIN_SPEED_DISPLAY_FACTOR && factor <= MAX_SPEED_DISPLAY_FACTOR;
    }

    /** Cluster/display calibration only. Never feed this value to distance integration. */
    public static Double displaySpeed(Double physicalSpeedKmh, double factor) {
        if (!validSpeedDisplayFactor(factor)) throw new IllegalArgumentException("Speed display factor");
        return physicalSpeedKmh == null || physicalSpeedKmh.isNaN() || physicalSpeedKmh.isInfinite()
                || physicalSpeedKmh < 0 || physicalSpeedKmh > 300 ? null : physicalSpeedKmh * factor;
    }

    /** Positive BMS heating indication only; a cached zero cannot prove physical inactivity. */
    public static Boolean batteryPtcWorking(Integer raw) {
        return raw != null && raw == 1 ? Boolean.TRUE : null;
    }

    public static String batteryPtcLabel(Boolean measuredHeating, Boolean climateSignal) {
        if (Boolean.TRUE.equals(measuredHeating)) return Lang.t("PTC АКБ · нагрев");
        if (Boolean.TRUE.equals(climateSignal)) return Lang.t("PTC АКБ · активен");
        if (Boolean.FALSE.equals(climateSignal)) return Lang.t("PTC АКБ · не активен");
        return Lang.t("PTC АКБ · нет данных");
    }

    public static Double odometer(Integer raw) {
        // MCU stores these counters as unsigned BE24; raw/10 km confirmed by owner.
        // All-one/out-of-range words cannot establish a physical distance.
        return raw == null || raw < 0 || raw >= 0xFFFFFF ? null : raw / 10.0;
    }

    public static Integer sunroofState(Integer raw) {
        return raw == null || raw < 0 || raw > 6 ? null : raw;
    }

    public static Boolean sunroofOpen(Integer raw) {
        Integer state = sunroofState(raw);
        return state == null ? null : state != 3;
    }

    /** Extracts the SDK getAjarStaTrunk raw byte; does not guess its physical enum. */
    public static Integer trunkAjar(Integer packedTailgate) {
        return packedTailgate == null ? null : (packedTailgate >>> 24) & 255;
    }

    public static Double voltage(Integer raw) {
        return raw == null || raw <= 0 || raw >= 65535 ? null : raw / 10.0;
    }

    public static Double soh(Integer raw) {
        return raw == null || raw < 0 || raw > 1000 ? null : raw / 10.0;
    }

    public static Double consumption(Integer raw) {
        // This is kWh/100 km. Never treat it as kW or signed regenerative power.
        return raw == null || raw < 0 || raw >= 65535 ? null : raw / 10.0;
    }

    public static Double tirePressure(Integer raw, Integer communication) {
        return raw == null || raw <= 0 || raw >= 255 ||
                communication == null || communication != 0 ? null : raw * 2.75;
    }

    public static Double tireTemperature(Integer raw, Integer communication) {
        return raw == null || raw < 0 || raw >= 255 ||
                communication == null || communication != 0 ? null : raw - 60.0;
    }

    public static Double batteryTemperature(Integer raw, Double calibratedOffset) {
        if (raw == null || raw < 0 || raw >= 255 || calibratedOffset == null ||
                calibratedOffset.isNaN() || calibratedOffset.isInfinite()) return null;
        double c = raw + calibratedOffset;
        return c >= -60 && c <= 120 ? c : null;
    }

    public static Integer remainingMinutes(Integer raw, Boolean charging) {
        // raw720 matched 12 h on this vehicle's cluster. Zero is not an ETA.
        return !Boolean.TRUE.equals(charging) || raw == null || raw <= 0 || raw >= 65535 ? null : raw;
    }

    public static Double stockHistoryAverage(int[] values) {
        if (values == null || values.length == 0) return null;
        long sum = 0;
        for (int value : values) {
            if (value < 0 || value >= 65535) return null;
            sum += value;
        }
        // The stock widget includes all 51 entries, including firmware padding.
        return sum / (double) values.length;
    }

    public static String gearLabel(Integer raw) {
        if (raw == null) return "—";
        switch (raw) {
            case 0: return "P";
            case 1: return "N";
            case 2: return "D";
            case 3: return "R";
            default: return "—";
        }
    }

    public static String driveModeLabel(Integer raw) {
        return raw != null && raw == 1 ? "ECO" : raw != null && raw == 2 ? "SPORT" : "—";
    }

    public static String recuperationLabel(Integer raw) {
        if (raw == null) return "—";
        switch (raw) {
            case 0: return Lang.t("Выключена"); // SDK ENERGY_RECUP_INTENSITY_OFF
            case 1: return Lang.t("Средняя");
            case 2: return Lang.t("Высокая");
            default: return "—";
        }
    }
}
