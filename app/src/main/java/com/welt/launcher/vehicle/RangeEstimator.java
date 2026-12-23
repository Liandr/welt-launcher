package com.welt.launcher.vehicle;

import com.welt.launcher.Lang;

/** Pure range policy; every energy/range value produced by AUTO is an estimate. */
public final class RangeEstimator {
    public enum Mode { SYSTEM, MANUAL, AUTO }

    /** Owner supplied 351.4 V * 150 Ah for this vehicle, 2026-11-17. Not a decoded BMS scale. */
    public static final double DEFAULT_NOMINAL_CAPACITY_KWH = 52.71;
    public static final int DEFAULT_WINDOW_KM = 50;
    private static final int MAX_RANGE_KM = 10000;

    private RangeEstimator() { }

    public static final class Result {
        public final Integer rangeKm;
        public final boolean estimated;
        public final String status;
        public final Double availableEnergyKwh, consumptionKwhPer100Km;
        public final int positiveBins, ignoredZeroBins;
        public final boolean healthAdjusted;

        private Result(Integer km, boolean estimate, String text, Double energy, Double consumption,
                       int positives, int zeroes, boolean health) {
            rangeKm = km; estimated = estimate; status = text;
            availableEnergyKwh = energy; consumptionKwhPer100Km = consumption;
            positiveBins = positives; ignoredZeroBins = zeroes; healthAdjusted = health;
        }
    }

    public static boolean validManualFactor(double factor) {
        return finite(factor) && factor >= 0 && factor <= 1;
    }

    public static boolean validWindow(int km) { return km == 10 || km == 50 || km == 100; }

    public static boolean validNominalCapacity(Double kwh) {
        return kwh != null && finite(kwh) && kwh >= 1 && kwh <= 200;
    }

    public static Mode modeOrSystem(String stored) {
        if (stored != null) {
            try { return Mode.valueOf(stored); } catch (IllegalArgumentException invalid) { }
        }
        return Mode.SYSTEM;
    }

    private static boolean finite(double value) { return !Double.isNaN(value) && !Double.isInfinite(value); }
    private static boolean percent(Double value) { return value != null && finite(value) && value >= 0 && value <= 100; }

    private static final class History {
        int positive, zeroes;
        Double mean;
        String error;
    }

    private static History inspect(int[] history) {
        History result = new History();
        if (history == null || history.length != 51) {
            result.error = Lang.t("нет штатной истории расхода");
            return result;
        }
        long sum = 0;
        for (int value : history) {
            if (value < 0 || value >= 65535) {
                result.error = Lang.t("некорректная штатная история");
                return result;
            }
            if (value == 0) result.zeroes++;
            else { result.positive++; sum += value; }
        }
        if (result.positive < 3) {
            result.error = Lang.t("мало истории расхода");
            return result;
        }
        double average = sum / (double) result.positive;
        if (!finite(average) || average < 1) result.error = Lang.t("расход недостаточен для оценки");
        else result.mean = average;
        return result;
    }

    /** OEM history is already kWh/100km. Zeros may be padding or genuine coasting. */
    public static Double positiveHistoryAverage(int[] history) { return inspect(history).mean; }

    public static Result evaluate(Mode mode, Integer systemRangeKm, double manualFactor,
                                  Double nominalCapacityKwh, Double socPercent, Double sohPercent,
                                  int windowKm, int[] history) {
        if (mode == null || !validManualFactor(manualFactor) || !validWindow(windowKm))
            throw new IllegalArgumentException("Range configuration");
        Integer stock = systemRangeKm != null && systemRangeKm >= 0 && systemRangeKm <= MAX_RANGE_KM
                ? systemRangeKm : null;
        if (mode == Mode.SYSTEM) return new Result(stock, false,
                stock == null ? Lang.t("Нет штатного запаса хода") : Lang.t("Штатный запас хода"), null, null, 0, 0, false);
        if (mode == Mode.MANUAL) return new Result(stock == null ? null :
                Integer.valueOf((int) Math.floor(stock * manualFactor + 0.000000001)), false,
                stock == null ? Lang.t("Ручной режим: нет штатного значения") : Lang.t("Ручная поправка к штатному значению"),
                null, null, 0, 0, false);

        // AUTO never substitutes a system range. A missing prerequisite stays explicit.
        if (!validNominalCapacity(nominalCapacityKwh)) return new Result(null, false,
                Lang.t("Авто: укажите номинальную ёмкость АКБ"), null, null, 0, 0, false);
        if (!percent(socPercent)) return new Result(null, false,
                Lang.t("Авто: нет достоверного SOC"), null, null, 0, 0, false);
        boolean health = percent(sohPercent);
        double energy = nominalCapacityKwh * socPercent / 100.0 * (health ? sohPercent / 100.0 : 1.0);
        String healthNote = health ? "" : Lang.t(" · без поправки SOH");
        if (energy == 0) return new Result(0, true,
                Lang.t("Авто: оценка по нулевой доступной энергии") + healthNote, 0.0, null, 0, 0, health);
        History inspected = inspect(history);
        if (inspected.mean == null) return new Result(null, false,
                Lang.t("Авто ") + windowKm + Lang.t(" км: ") + inspected.error + healthNote,
                energy, null, inspected.positive, inspected.zeroes, health);
        double km = energy * 100.0 / inspected.mean;
        if (!finite(km) || km < 0 || km > MAX_RANGE_KM + 0.000000001) return new Result(null, false,
                Lang.t("Авто: результат вне диапазона") + healthNote,
                energy, inspected.mean, inspected.positive, inspected.zeroes, health);
        String description = Lang.t("Оценка · штатная история ") + windowKm + Lang.t(" км, покрытие неизвестно");
        if (inspected.zeroes > 0) description += Lang.t(" · нулевые точки исключены");
        return new Result((int) Math.min(MAX_RANGE_KM, Math.floor(km + 0.000000001)), true,
                description + healthNote, energy, inspected.mean, inspected.positive, inspected.zeroes, health);
    }
}
