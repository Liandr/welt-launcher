package com.welt.launcher.vehicle;

import java.security.MessageDigest;

/** Fixed, firmware-audited commands. The caller cannot supply a native service or transaction. */
final class VoiceVehicleCommands {
    static final int WINDOW = 3, SUNROOF = 4, SUNSHADE = 20;
    static final int OPEN = 1, CLOSE = 2;
    static final int DRIVER = 0, PASSENGER = 1, ALL = 4;
    static final String VOICE_PACKAGE = "com.welt.wake";
    static final String VOICE_CERTIFICATE_SHA256 =
            "2e606126b253071890aff7865389038e997115fc5e71b4f7dd9240dba595e5fb";

    interface Transport { Integer call(String service, int transaction, int... args); }

    static final class Result {
        final String status, code, message;
        String reason;
        int sentCount;
        Integer requestedRaw, syncBefore, expectedDriverRaw, expectedPassengerRaw;
        Integer requestedFanRaw, expectedFanRaw;
        Integer requestedRearDefogEnabled, expectedRearDefogEnabled;
        Integer requestedCycleMode, expectedCycleMode;
        Integer requestedAcEnabled, expectedAcEnabled;
        Integer requestedHandlesExtended;
        Integer requestedShadeRaw, expectedShadeRaw;
        Integer expectedDriverSeatHeatRaw, expectedPassengerSeatHeatRaw;
        Result(String status, String code, String message) {
            this.status = status; this.code = code; this.message = message;
        }
    }

    static boolean authorized(int uid, String[] packages, int packageUid, byte[][] certificates) {
        if (uid < 0 || uid != packageUid || packages == null || certificates == null
                || certificates.length != 1 || certificates[0] == null) return false;
        boolean ownsPackage = false;
        for (String name : packages) if (VOICE_PACKAGE.equals(name)) ownsPackage = true;
        if (!ownsPackage) return false;
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(certificates[0]);
            StringBuilder hex = new StringBuilder(64);
            char[] alphabet = "0123456789abcdef".toCharArray();
            for (byte value : digest) {
                hex.append(alphabet[(value & 255) >>> 4]);
                hex.append(alphabet[value & 15]);
            }
            return VOICE_CERTIFICATE_SHA256.equals(hex.toString());
        } catch (java.security.NoSuchAlgorithmException unavailable) { return false; }
    }

    static void validateBody(int kind, int operation, int target) {
        if ((kind != WINDOW && kind != SUNROOF && kind != SUNSHADE) || (operation != OPEN && operation != CLOSE)
                || target < 0 || target > ALL || ((kind == SUNROOF || kind == SUNSHADE) && target != ALL))
            throw new IllegalArgumentException("Unsupported body command");
    }

    /** The speed alert of the launcher is a setting of the screen, not a command to the car. */
    static void validateSpeedAlert(int enabled) {
        if (enabled != 0 && enabled != 1) throw new IllegalArgumentException("Unsupported speed alert state");
    }

    static void validateSpeedLimit(int kmh) {
        if (!AlertConfig.validSpeed(kmh)) throw new IllegalArgumentException("Unsupported speed of the alert");
    }

    static void validateTemperature(int halfDegrees, int target) {
        if (halfDegrees < 32 || halfDegrees > 64
                || (target != DRIVER && target != PASSENGER && target != ALL))
            throw new IllegalArgumentException("Unsupported temperature command");
    }

    static void validatePayloadSize(int transaction, int bytes) {
        int expected;
        switch (transaction) {
            case 1: case 4: case 8: case 10: case 13: case 15: case 16: expected = 0; break;
            case 2: expected = 12; break;
            case 3: case 14: expected = 8; break;
            case 5: case 6: case 7: case 9: case 17: case 18: expected = 4; break;
            default: throw new IllegalArgumentException("Unsupported transaction");
        }
        if (bytes != expected) throw new IllegalArgumentException("Unexpected transaction arguments");
    }

    static int temperatureRaw(int halfDegrees) {
        validateTemperature(halfDegrees, DRIVER);
        return halfDegrees == 32 ? 31 : halfDegrees == 64 ? 32 : halfDegrees - 33;
    }

    static void validateFan(int level) {
        if (level < 1 || level > 8) throw new IllegalArgumentException("Unsupported fan level");
    }

    static void validateSeatHeat(int target, int enabled) {
        if ((target != DRIVER && target != PASSENGER && target != ALL) || (enabled != 0 && enabled != 1))
            throw new IllegalArgumentException("Unsupported front seat heat command");
    }

    static boolean validSeatHeatState(Integer raw) {
        // Actual MCU RX represents the binary heater state as OFF0 / ON3.
        return raw != null && (raw == 0 || raw == 3);
    }

    static final class SeatHeatSnapshot {
        final Boolean equipped;
        final Integer driverRaw, passengerRaw;
        SeatHeatSnapshot(Boolean equipped, Integer driverRaw, Integer passengerRaw) {
            this.equipped = equipped; this.driverRaw = driverRaw; this.passengerRaw = passengerRaw;
        }
    }

    static SeatHeatSnapshot seatHeatSnapshot(Transport transport, Integer equipped) {
        if (equipped == null || (equipped != 0 && equipped != 1))
            return new SeatHeatSnapshot(null, null, null);
        if (equipped == 0) return new SeatHeatSnapshot(Boolean.FALSE, null, null);
        Integer driver = transport.call("yfaircondition", 35, DRIVER);
        Integer passenger = transport.call("yfaircondition", 35, PASSENGER);
        return new SeatHeatSnapshot(Boolean.TRUE, validSeatHeatState(driver) ? driver : null,
                validSeatHeatState(passenger) ? passenger : null);
    }

    static Result seatHeat(Transport transport, int target, int enabled, Integer equipped) {
        validateSeatHeat(target, enabled);
        int requested = enabled == 1 ? 3 : 0;
        if (equipped == null || (equipped != 0 && equipped != 1))
            return seatHeatBlocked("seat_heat_equipment_unknown", "Нет данных комплектации подогрева сидений", "equipment");
        if (equipped != 1)
            return seatHeatBlocked("seat_heat_unsupported", "Подогрев сидений не заявлен комплектацией", "equipment");
        // Stock VoiceService checks exactly ON2 even for OFF. Seat heat does not
        // require master HVAC, and must never implicitly enable HVAC or AUTO.
        Integer power = transport.call("yfcarinfo", 22);
        if (power == null || power != 2)
            return seatHeatBlocked("vehicle_not_ready", "Автомобиль не готов", "power");
        Integer driver = target == PASSENGER ? null : transport.call("yfaircondition", 35, DRIVER);
        Integer passenger = target == DRIVER ? null : transport.call("yfaircondition", 35, PASSENGER);
        // Preflight every selected seat before either write; unknown state is
        // not an invitation to overwrite a potentially unsupported position.
        if ((target != PASSENGER && !validSeatHeatState(driver))
                || (target != DRIVER && !validSeatHeatState(passenger)))
            return seatHeatBlocked("seat_heat_state_unknown", "Нет подтверждённого состояния подогрева сидений", "state");
        Result result = seatHeatResult("sent", "already_at_target", "Подогрев уже в нужном состоянии",
                target, requested, 0, null);
        for (int position = DRIVER; position <= PASSENGER; position++) {
            if ((target == DRIVER && position == PASSENGER) || (target == PASSENGER && position == DRIVER)) continue;
            Integer before = position == DRIVER ? driver : passenger;
            if (before == requested) continue;
            Integer accepted = transport.call("yfaircondition", 34, position, requested);
            if (accepted == null || accepted != 1)
                return seatHeatResult("fail", "native_rejected", "Не удалось подтвердить отправку команды подогрева",
                        target, requested, result.sentCount, "native");
            result.sentCount++;
        }
        return result.sentCount == 0 ? result : seatHeatResult("sent", "sent", "Команда подогрева отправлена",
                target, requested, result.sentCount, null);
    }

    private static Result seatHeatBlocked(String code, String message, String reason) {
        Result result = blocked(code, message);
        result.reason = reason;
        return result;
    }

    private static Result seatHeatResult(String status, String code, String message,
                                         int target, int requested, int sentCount, String reason) {
        Result result = new Result(status, code, message);
        result.reason = reason;
        if (target != PASSENGER) result.expectedDriverSeatHeatRaw = requested;
        if (target != DRIVER) result.expectedPassengerSeatHeatRaw = requested;
        result.sentCount = sentCount;
        return result;
    }

    static Result fan(Transport transport, int level) {
        validateFan(level);
        Integer power = transport.call("yfcarinfo", 22);
        if (power == null || power != 2) return blocked("vehicle_not_ready", "Автомобиль не готов");
        Integer enabled = transport.call("yfaircondition", 4);
        if (enabled == null || (enabled != 0 && enabled != 1))
            return blocked("climate_unknown", "Нет подтверждённого состояния климатической системы");
        if (enabled == 0) return blocked("climate_off", "Сначала включите климатическую систему");
        // This is the one-int SET used by SystemUI.switchBlowerGrade; UI grade equals native level.
        Integer accepted = transport.call("yfaircondition", 13, level);
        if (accepted == null || accepted != 1)
            return fail("native_rejected", "Нет подтверждения отправки скорости вентилятора");
        Result result = new Result("sent", "sent", "Команда вентилятора отправлена");
        result.requestedFanRaw = level; result.expectedFanRaw = level; result.sentCount = 1;
        return result;
    }

    static void validateRearDefog(int enabled) {
        if (enabled != 0 && enabled != 1) throw new IllegalArgumentException("Unsupported rear defog state");
    }

    static void validateIntake(int mode) {
        // Native readback may report AUTO2; the audited UI only selects OUTER0/INNER1.
        if (mode != 0 && mode != 1) throw new IllegalArgumentException("Unsupported intake mode");
    }

    static Result rearDefog(Transport transport, int enabled, Integer equipped) {
        validateRearDefog(enabled);
        if (equipped == null || (equipped != 0 && equipped != 1))
            return blocked("rear_defog_equipment_unknown", "Нет подтверждённых данных обогрева заднего стекла");
        if (equipped != 1)
            return blocked("rear_defog_unsupported", "Обогрев заднего стекла не заявлен комплектацией");
        Integer power = transport.call("yfcarinfo", 22);
        if (power == null || power != 2) return blocked("vehicle_not_ready", "Автомобиль не готов");
        Integer current = transport.call("yfaircondition", 20);
        if (current == null || (current != 0 && current != 1))
            return blocked("rear_defog_unknown", "Нет подтверждённого состояния обогрева заднего стекла");
        Result result = new Result("sent", current == enabled ? "already_at_target" : "sent",
                current == enabled ? "Настройка обогрева уже установлена" : "Команда обогрева отправлена");
        result.requestedRearDefogEnabled = enabled;
        result.expectedRearDefogEnabled = enabled;
        if (current == enabled) return result;
        // SDK setRearDefog(bool): GET20/SET19, also used by the stock voice adapter.
        // No master HVAC or AUTO write: rear electric defog is a separate control.
        Integer accepted = transport.call("yfaircondition", 19, enabled);
        if (accepted == null || accepted != 1)
            return fail("native_rejected", "Нет подтверждения отправки команды обогрева");
        result.sentCount = 1;
        return result;
    }

    static Result intake(Transport transport, int mode) {
        validateIntake(mode);
        Integer power = transport.call("yfcarinfo", 22);
        if (power == null || power != 2) return blocked("vehicle_not_ready", "Автомобиль не готов");
        Integer current = transport.call("yfaircondition", 27);
        if (current == null || current < 0 || current > 2)
            return blocked("intake_unknown", "Нет подтверждённого режима забора воздуха");
        Result result = new Result("sent", current == mode ? "already_at_target" : "sent",
                current == mode ? "Режим забора воздуха уже установлен" : "Команда забора воздуха отправлена");
        result.requestedCycleMode = mode;
        result.expectedCycleMode = mode;
        if (current == mode) return result;
        // SystemUI setCycleMode: OUTER0, INNER1; readback AUTO2 is accepted, never written.
        // The stock cycle button remains enabled with master HVAC off while power is ON.
        Integer accepted = transport.call("yfaircondition", 26, mode);
        if (accepted == null || accepted != 1)
            return fail("native_rejected", "Нет подтверждения отправки режима забора воздуха");
        result.sentCount = 1;
        return result;
    }

    static void validateClimatePower(int enabled) {
        if (enabled != 0 && enabled != 1) throw new IllegalArgumentException("Unsupported climate power state");
    }

    static Result climatePower(Transport transport, int enabled) {
        validateClimatePower(enabled);
        Integer power = transport.call("yfcarinfo", 22);
        if (power == null || power != 2) return blocked("vehicle_not_ready", "Автомобиль не готов");
        Integer current = transport.call("yfaircondition", 4);
        if (current == null || (current != 0 && current != 1))
            return blocked("climate_unknown", "Нет подтверждённого состояния климатической системы");
        Result result = new Result("sent", current == enabled ? "already_at_target" : "sent",
                current == enabled ? "Климатическая система уже в нужном состоянии" : "Команда климатической системе отправлена");
        result.requestedAcEnabled = enabled;
        result.expectedAcEnabled = enabled;
        if (current == enabled) return result;
        // Stock SystemUI.switchAcEnable uses enable(bool), native SET3/GET4.
        // No separate AUTO, compressor-work-mode, temperature, fan, SYNC or display write.
        Integer accepted = transport.call("yfaircondition", 3, enabled);
        if (accepted == null || accepted != 1)
            return fail("native_rejected", "Нет подтверждения отправки команды климатической системе");
        result.sentCount = 1;
        return result;
    }

    static Result extendHandles(Transport transport, Integer equipped) {
        if (equipped == null || (equipped != 0 && equipped != 1))
            return blocked("handles_equipment_unknown", "Нет подтверждённых данных о выдвижных ручках");
        if (equipped != 1) return blocked("handles_unsupported", "Выдвижные ручки не заявлены комплектацией");
        Integer power = transport.call("yfcarinfo", 22);
        if (power == null || power < 1 || power > 3)
            return blocked("vehicle_not_ready", "Нет подтверждённого питания автомобиля");
        Integer speed = transport.call("yfcarinfo", 15);
        if (speed == null || speed < 0 || speed > 65534 || speed * 0.05625 > 300)
            return blocked("speed_unknown", "Нет подтверждённых данных о скорости");
        // Voice requires an actual zero speed; the existing panel's below-3 km/h gate is unchanged.
        if (speed != 0)
            return blocked("vehicle_moving", "Для выдвижения ручек остановите автомобиль");
        Integer accepted = transport.call("yfcarcontrol", 76, 1);
        if (accepted == null || accepted != 1)
            return fail("native_rejected", "Нет подтверждения отправки команды ручкам");
        Result result = new Result("sent", "sent", "Команда выдвижения ручек отправлена; положение не подтверждено");
        result.requestedHandlesExtended = 1;
        result.sentCount = 1;
        return result;
    }

    static Result body(Transport transport, int kind, int operation, int target) {
        return body(transport, kind, operation, target, null);
    }

    static Result body(Transport transport, int kind, int operation, int target, Integer shadeEquipped) {
        validateBody(kind, operation, target);
        if (kind == SUNSHADE) return sunshade(transport, operation, shadeEquipped);
        // The actual carService vtable points setCarWindow to a constant-false stub.
        if (kind == WINDOW) return blocked("unsupported_backend",
                "Прошивка не поддерживает управление стёклами с ГУ");
        Integer power = transport.call("yfcarinfo", 22);
        if (power == null || power != 2) return blocked("vehicle_not_ready", "Автомобиль не готов");
        Integer roof = transport.call("yfcarcontrol", 46);
        if (roof == null || roof < 0 || roof >= 7)
            return blocked("roof_not_ready", "Нет подтверждённых данных люка");
        if (roof == 2 || roof == 4)
            return blocked("roof_antipinch", "Сработала защита люка от защемления");
        if (roof == (operation == OPEN ? 6 : 3))
            return new Result("sent", "already_at_target", "Люк уже в нужном положении");
        // Stock VoiceService starts a full opening cycle only from FULLY_CLOSE.
        if (operation == OPEN && roof != 3)
            return blocked("roof_not_closed", "Для полного открытия сначала закройте люк");
        Integer accepted = transport.call("yfcarcontrol", 37, operation == OPEN ? 0 : 1);
        if (accepted == null || accepted != 1)
            return fail("native_rejected", "Нет подтверждения отправки команды люку");
        Result result = new Result("sent", "sent", "Команда люку отправлена");
        result.sentCount = 1;
        return result;
    }

    static boolean validShadeState(Integer state) {
        return state != null && (state == 1 || state == 2 || state == 3 || state == 4 || state == 6);
    }

    private static Result sunshade(Transport transport, int operation, Integer equipped) {
        if (equipped == null || (equipped != 0 && equipped != 1))
            return blocked("shade_equipment_unknown", "Нет подтверждённых данных об оснащении люком");
        if (equipped != 1) return blocked("shade_unsupported", "Люк не заявлен комплектацией");
        Integer power = transport.call("yfcarinfo", 22);
        if (power == null || power != 2) return blocked("vehicle_not_ready", "Автомобиль не готов");
        Integer current = transport.call("yfcarcontrol", 40);
        if (!validShadeState(current))
            return blocked("shade_not_ready", "Нет подтверждённого положения шторки люка");
        int expected = operation == OPEN ? 6 : 3;
        Result result = new Result("sent", current == expected ? "already_at_target" : "sent",
                current == expected ? "Шторка люка уже в нужном положении" : "Команда шторке люка отправлена");
        result.requestedShadeRaw = expected;
        result.expectedShadeRaw = expected;
        if (current == expected) return result;
        // Separate native sunshade setter. Never invoke glass SET37, including its 4/5 actions.
        Integer accepted = transport.call("yfcarcontrol", 39, operation == OPEN ? 1 : 0);
        if (accepted == null || accepted != 1)
            return fail("native_rejected", "Нет подтверждения отправки команды шторке люка");
        result.sentCount = 1;
        return result;
    }

    static Result temperature(Transport transport, int halfDegrees, int target) {
        validateTemperature(halfDegrees, target);
        if (target != ALL) return temperatureStep(transport, halfDegrees, target);
        Result driver = temperatureStep(transport, halfDegrees, DRIVER);
        if (!"sent".equals(driver.status) || driver.syncBefore == null || driver.syncBefore == 1)
            return driver;
        Result passenger = temperatureStep(transport, halfDegrees, PASSENGER);
        if (!"sent".equals(passenger.status)) {
            if (driver.sentCount == 0) return passenger;
            Result partial = fail("partial_send", "Отправлен только шаг температуры водителя");
            partial.sentCount = driver.sentCount;
            partial.requestedRaw = driver.requestedRaw;
            partial.syncBefore = driver.syncBefore;
            partial.expectedDriverRaw = driver.expectedDriverRaw;
            return partial;
        }
        driver.sentCount += passenger.sentCount;
        driver.expectedPassengerRaw = passenger.expectedPassengerRaw;
        return driver;
    }

    private static Result temperatureStep(Transport transport, int halfDegrees, int zone) {
        Integer power = transport.call("yfcarinfo", 22);
        if (power == null || power != 2) return blocked("vehicle_not_ready", "Автомобиль не готов");
        Integer sync = transport.call("yfaircondition", 25);
        if (sync == null || (sync != 0 && sync != 1))
            return blocked("sync_unknown", "Нет подтверждённых данных SYNC");
        if (zone == PASSENGER && sync == 1)
            return blocked("passenger_sync_enabled", "Для отдельной температуры пассажира сначала выключите SYNC");
        Integer current = transport.call("yfaircondition", 12, zone);
        if (current == null || current < 0 || current > 32)
            return blocked("temperature_unknown", "Нет подтверждённой температуры");
        if (zone == DRIVER && sync == 1) {
            Integer passenger = transport.call("yfaircondition", 12, PASSENGER);
            if (passenger == null || passenger < 0 || passenger > 32)
                return blocked("temperature_unknown", "Нет подтверждённой температуры пассажира");
            if (!current.equals(passenger))
                return blocked("sync_inconsistent", "Синхронизация зон не подтверждена");
        }
        int targetRaw = temperatureRaw(halfDegrees);
        int ordinal = current == 31 ? 0 : current == 32 ? 32 : current + 1;
        int targetOrdinal = halfDegrees - 32;
        int nextOrdinal = ordinal + Integer.signum(targetOrdinal - ordinal);
        int nextRaw = nextOrdinal == 0 ? 31 : nextOrdinal == 32 ? 32 : nextOrdinal - 1;
        Result result = new Result("sent", "sent", "Команда температуры отправлена");
        result.requestedRaw = targetRaw;
        result.syncBefore = sync;
        if (zone == DRIVER) result.expectedDriverRaw = nextRaw;
        else result.expectedPassengerRaw = nextRaw;
        if (sync == 1) result.expectedPassengerRaw = nextRaw;
        if (ordinal == targetOrdinal) {
            Result unchanged = new Result("sent", "already_at_target", "Температура уже установлена");
            unchanged.requestedRaw = targetRaw; unchanged.syncBefore = sync;
            unchanged.expectedDriverRaw = result.expectedDriverRaw;
            unchanged.expectedPassengerRaw = result.expectedPassengerRaw;
            return unchanged;
        }
        Integer freshSync = transport.call("yfaircondition", 25);
        if (!sync.equals(freshSync)) return blocked("sync_changed", "Состояние SYNC изменилось");
        // Actual SystemUI uses these one-int INC/DEC methods. Absolute native SET failed
        // on the vehicle despite existing in the SDK; never send its two-int transaction.
        Integer accepted = transport.call("yfaircondition", targetOrdinal > ordinal ? 10 : 11, zone);
        if (accepted == null || accepted != 1)
            return fail("native_rejected", "Нет подтверждения отправки шага температуры");
        result.sentCount = 1;
        return result;
    }

    private static Result blocked(String code, String message) { return new Result("blocked", code, message); }
    private static Result fail(String code, String message) { return new Result("fail", code, message); }
}
