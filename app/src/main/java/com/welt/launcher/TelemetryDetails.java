package com.welt.launcher;

import com.welt.launcher.vehicle.Equipment;
import com.welt.launcher.vehicle.RangeEstimator;
import com.welt.launcher.vehicle.TripStatistics;
import com.welt.launcher.vehicle.VehicleState;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** A display catalog for the current read-only snapshot, independent of the UI. */
public final class TelemetryDetails {
    private static final String UNKNOWN = "—";
    private static final String CONSUMPTION = Lang.key("кВт·ч/100 км");
    private static final String AIR = "yfaircondition / ";
    private static final String INFO = "yfcarinfo / ";
    private static final String CONTROL = "yfcarcontrol / ";
    private static final String CALCULATED = Lang.key("Расчёт лаунчера");
    private static final String NO_SCALE = Lang.key("Физическая шкала не подтверждена");
    private static final String[] CORNERS = {
            Lang.key("Передняя левая"), Lang.key("Передняя правая"), Lang.key("Задняя левая"), Lang.key("Задняя правая")
    };
    private static final String[] WHEELS = {
            Lang.key("Переднее левое"), Lang.key("Переднее правое"), Lang.key("Заднее левое"), Lang.key("Заднее правое")
    };
    private static final String[] POWER = { Lang.key("Выключено"), Lang.key("ACC (резерв SDK)"), Lang.key("Включено"), Lang.key("START (резерв SDK)") };
    private static final String[] POWERTRAIN = { Lang.key("Выключена"), Lang.key("Ожидание"), "READY", Lang.key("Аварийное отключение") };
    private static final String[] ROOF = { Lang.key("Приподнят"), Lang.key("Вентиляция"), Lang.key("Защита от защемления"),
            Lang.key("Закрыт"), Lang.key("Защита от защемления"), Lang.key("Приоткрыт"), Lang.key("Открыт") };
    private static final String[] TIRE_WARNINGS = { Lang.key("Норма"), Lang.key("Низкое давление"), Lang.key("Высокое давление"),
            Lang.key("Высокая температура"), Lang.key("Неисправность датчика"), Lang.key("Быстрая утечка"),
            Lang.key("Низкое напряжение датчика"), Lang.key("Неизвестный статус") };

    public static final class Row {
        public final String label;
        public final String value;
        public final String detail;

        Row(String label, String value, String detail) {
            this.label = label;
            this.value = value;
            this.detail = detail;
        }
    }

    public static final class Section {
        public final String title;
        public final List<Row> rows;

        Section(String title, List<Row> rows) {
            this.title = title;
            this.rows = Collections.unmodifiableList(rows);
        }
    }

    private TelemetryDetails() {}

    public static List<Section> sections(VehicleState state, QuickControlsState controls) {
        VehicleState car = state == null ? new VehicleState() : state;
        List<Section> sections = new ArrayList<Section>();
        sections.add(motion(car));
        sections.add(trip(car));
        sections.add(range(car));
        sections.add(battery(car));
        sections.add(charging(car));
        sections.add(body(car));
        sections.add(climate(car));
        Equipment equipment = car.equipment;
        if (equipment.hasFuelHeater || equipment.hasBatteryPtcHeating || equipment.heatConfig == 1) {
            sections.add(heating(car));
        }
        if (equipment.hasTpms) sections.add(tires(car));
        if (equipment.hasAutoHold || equipment.hasCreep || equipment.hasHdc) {
            sections.add(controls(equipment, controls));
        }
        sections.add(sources(car));
        return Collections.unmodifiableList(sections);
    }

    private static Section motion(VehicleState car) {
        return section(Lang.t("Движение"),
                number(Lang.t("Скорость автомобиля"), car.physicalSpeedKmh, 1, Lang.t("км/ч"), INFO + Lang.t("15 · до поправки")),
                number(Lang.t("Скорость на экране"), car.speedKmh, 1, Lang.t("км/ч"), Lang.t(CALCULATED) + Lang.t(" · с поправкой к приборке")),
                code(Lang.t("Передача"), car.gearLabel(), car.gearRaw, INFO + "16"),
                code(Lang.t("Режим движения"), car.driveModeLabel(), car.driveModeRaw, INFO + "34"),
                code(Lang.t("Рекуперация"), car.recuperationLabel(), car.recuperationLevel, INFO + Lang.t("8 · выбранная интенсивность")),
                flag(Lang.t("Педаль тормоза"), car.brakePressed, Lang.t("Нажата"), Lang.t("Отпущена"), INFO + "17"),
                code(Lang.t("Питание автомобиля"), enumLabel(car.powerModeRaw, POWER), car.powerModeRaw, INFO + "22"),
                code(Lang.t("Силовая установка"), enumLabel(car.powertrainModeRaw, POWERTRAIN), car.powertrainModeRaw, INFO + "24"));
    }

    private static Section trip(VehicleState car) {
        TripStatistics.Snapshot trip = car.trip;
        return section(Lang.t("Поездка и одометр"),
                number(Lang.t("Общий пробег"), car.odometerKm, 1, Lang.t("км"), INFO + "7 (0)"),
                number("Trip A", car.tripAKm, 1, Lang.t("км"), INFO + "7 (1)"),
                number("Trip B", car.tripBKm, 1, Lang.t("км"), INFO + "7 (2)"),
                trip != null && trip.byOdometer
                        ? number(Lang.t("Расстояние поездки"), trip.distanceKm, 1, Lang.t("км"), Lang.t("Разность показаний одометра"))
                        : estimate(Lang.t("Расстояние поездки"), trip == null ? null : trip.distanceKm, 2, Lang.t("км"),
                                Lang.t("По скорости: одометр на старте неизвестен")),
                estimate(Lang.t("Расстояние по скорости"), trip == null ? null : trip.integratedKm, 2, Lang.t("км"),
                        trip != null && trip.incomplete ? Lang.t("Возможны пропуски данных о движении") : Lang.t("Интеграл скорости")),
                number(Lang.t("Максимальная скорость"), trip == null ? null : trip.physicalMaxSpeedKmh, 1, Lang.t("км/ч"),
                        Lang.t(CALCULATED) + Lang.t(" · до поправки")),
                number(Lang.t("Максимум на экране"), trip == null ? null : trip.maxSpeedKmh, 1, Lang.t("км/ч"),
                        Lang.t(CALCULATED) + Lang.t(" · с поправкой к приборке")),
                estimate(Lang.t("Потраченная энергия"), trip == null ? null : trip.estimatedConsumptionKwh, 2, Lang.t("кВт·ч"),
                        trip != null && trip.energyIncomplete ? Lang.t("Возможны пропуски данных о расходе") : Lang.t("Оценка по расходу и расстоянию")),
                estimate(Lang.t("Пробег с данными о расходе"), trip == null ? null : trip.energyDistanceKm, 2, Lang.t("км"),
                        Lang.t("Расстояние, вошедшее в оценку энергии")),
                row(Lang.t("Начало поездки"), trip == null || trip.startedWallMs <= 0 ? UNKNOWN :
                        new SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.ROOT).format(new Date(trip.startedWallMs)),
                        Lang.t("Часы ГУ · начало учёта в лаунчере")));
    }

    private static Section range(VehicleState car) {
        List<Row> rows = new ArrayList<Row>();
        rows.add(number(Lang.t("Мгновенный расход"), car.actualConsumption, 1, Lang.t(CONSUMPTION),
                INFO + Lang.t("9 · при остановке кэш может сохранять последнее показание")));
        rows.add(average(10, 2, car.consumption10, car.history10));
        rows.add(average(50, 10, car.consumption50, car.history50));
        rows.add(average(100, 20, car.consumption100, car.history100));
        rows.add(number(Lang.t("Штатный запас хода"), car.systemRangeKm, 0, Lang.t("км"), INFO + "11"));
        rows.add(row(Lang.t("Запас хода на экране"), displayNumber(car.rangeKm, 0, Lang.t("км"), car.rangeEstimated), car.rangeStatus));
        if (car.rangeMode == RangeEstimator.Mode.MANUAL) {
            rows.add(number(Lang.t("Ручной коэффициент"), car.rangeManualFactor, 2, "", Lang.t("Настройка лаунчера")));
        }
        if (car.rangeMode == RangeEstimator.Mode.AUTO) {
            rows.add(number(Lang.t("Окно прогноза"), car.rangeAutoWindowKm, 0, Lang.t("км"), Lang.t("Настройка лаунчера")));
            rows.add(estimate(Lang.t("Доступная энергия для прогноза"), car.rangeAvailableEnergyKwh, 2, Lang.t("кВт·ч"),
                    Lang.t("Расчёт по заряду и заданной ёмкости, с поправкой SOH при наличии")));
            rows.add(number(Lang.t("Расход для прогноза"), car.rangeConsumptionKwhPer100Km, 1, Lang.t(CONSUMPTION),
                    Lang.t("Среднее положительных отсчётов за последние ") + car.rangeAutoWindowKm + Lang.t(" км")));
        }
        return new Section(Lang.t("Расход и запас хода"), rows);
    }

    private static Row average(int distanceKm, int interval, Double average, int[] history) {
        String source = "ICarInfo / 13 (" + interval + Lang.t(") · покрытие окна неизвестно");
        if (history != null && history.length > 0) source += Lang.t(" · отсчётов ") + history.length;
        return number(Lang.t("Средний расход · ") + distanceKm + Lang.t(" км"), average, 1, Lang.t(CONSUMPTION), source);
    }

    private static Section battery(VehicleState car) {
        List<Row> rows = new ArrayList<Row>(Arrays.asList(
                number(Lang.t("Заряд SOC"), car.socPercent, 1, "%", CONTROL + "60 (10)"),
                number(Lang.t("Здоровье SOH"), car.batterySohPercent, 1, "%", INFO + "13 (4)"),
                number(Lang.t("Напряжение тяговой батареи"), car.batteryVoltage, 1, Lang.t("В"), INFO + "13 (5)"),
                raw(Lang.t("Сопротивление изоляции"), car.isolationResistanceRaw, INFO + "13 (6) · " + Lang.t(NO_SCALE)),
                raw(Lang.t("Код ёмкости"), car.batteryCapacityRaw, INFO + "13 (0) · " + Lang.t(NO_SCALE)),
                raw(Lang.t("Код средней температуры"), car.batteryTemperatureRaw, INFO + "13 (1) · " + Lang.t(NO_SCALE)),
                raw(Lang.t("Код максимальной температуры"), car.batteryTemperatureMaxRaw, INFO + "13 (2) · " + Lang.t(NO_SCALE)),
                raw(Lang.t("Код минимальной температуры"), car.batteryTemperatureMinRaw, INFO + "13 (3) · " + Lang.t(NO_SCALE))));
        if (car.isolationResistanceKOhm != null) {
            rows.set(3, number(Lang.t("Сопротивление изоляции"), car.isolationResistanceKOhm, 1, Lang.t("кОм"),
                    INFO + "13 (6)" + codeDetail(car.isolationResistanceRaw)));
        }
        if (car.batteryChargeKwh != null) {
            rows.add(number(Lang.t("Остаток энергии"), car.batteryChargeKwh, 1, Lang.t("кВт·ч"), null));
        }
        if (car.batteryTempC != null) {
            rows.add(number(Lang.t("Средняя температура батареи"), car.batteryTempC, 1, "°C",
                    Lang.t("Значение после сопоставления в настройках")));
        }
        return new Section(Lang.t("Тяговая батарея"), rows);
    }

    private static Section charging(VehicleState car) {
        return section(Lang.t("Зарядка и порты"),
                flag(Lang.t("Зарядка"), car.charging, Lang.t("Идёт"), Lang.t("Не идёт"), Lang.t("Сводка флагов AC и DC")),
                number(Lang.t("До окончания зарядки"), car.chargeMinutesRemaining, 0, Lang.t("мин"), CONTROL + Lang.t("60 (11) · при активной зарядке")),
                flag(Lang.t("Медленная зарядка · AC"), car.chargingSlow, Lang.t("Активна"), Lang.t("Не активна"), CONTROL + "60 (7)"),
                flag(Lang.t("Кабель AC"), car.connectorsPresent[1], Lang.t("Подключён"), Lang.t("Отсоединён"), CONTROL + "60 (6)"),
                flag(Lang.t("Лючок AC"), car.chargePortsOpen[1], Lang.t("Открыт"), Lang.t("Закрыт"), CONTROL + "43 (1)"),
                flag(Lang.t("Быстрая зарядка · DC"), car.chargingFast, Lang.t("Активна"), Lang.t("Не активна"), CONTROL + "60 (3)"),
                flag(Lang.t("Кабель DC"), car.connectorsPresent[0], Lang.t("Подключён"), Lang.t("Отсоединён"), CONTROL + "60 (2)"),
                flag(Lang.t("Лючок DC"), car.chargePortsOpen[0], Lang.t("Открыт"), Lang.t("Закрыт"), CONTROL + "43 (0)"));
    }

    private static Section body(VehicleState car) {
        List<Row> rows = new ArrayList<Row>();
        for (int i = 0; i < CORNERS.length; ++i) {
            rows.add(flag(Lang.t(CORNERS[i]) + Lang.t(" дверь"), car.doorsOpen[i], Lang.t("Открыта"), Lang.t("Закрыта"), INFO + "5 (" + i + ")"));
        }
        if (car.equipment.hasSunroof) {
            rows.add(code(Lang.t("Люк"), enumLabel(car.sunroofRaw, ROOF), car.sunroofRaw, CONTROL + "46"));
        }
        if (car.equipment.hasRearDefog) {
            rows.add(onOff(car.rearDefogLabel(), car.rearDefogEnabled, AIR + Lang.t("20 · состояние штатного выключателя")));
        }
        if (car.equipment.hasSeatHeating) {
            rows.add(onOff(Lang.t("Обогрев сиденья водителя"), car.driverSeatHeating, AIR + Lang.t("35 (0) · сигнал переднего левого сиденья")));
            rows.add(onOff(Lang.t("Обогрев сиденья пассажира"), car.passengerSeatHeating, AIR + Lang.t("35 (1) · сигнал переднего правого сиденья")));
        }
        if (car.positionLightsOn != null) rows.add(onOff(Lang.t("Габариты"), car.positionLightsOn, null));
        if (car.lowBeamOn != null) rows.add(onOff(Lang.t("Ближний свет"), car.lowBeamOn, null));
        if (car.highBeamOn != null) rows.add(onOff(Lang.t("Дальний свет"), car.highBeamOn, null));
        return new Section(Lang.t("Кузов"), rows);
    }

    private static Section climate(VehicleState car) {
        return section(Lang.t("Климат салона"),
                onOff(Lang.t("Климатическая система"), car.climateEnabled, AIR + Lang.t("4 · состояние системы")),
                setpoint(Lang.t("Уставка водителя"), car.driverSetpointRaw, AIR + "12 (0)"),
                setpoint(Lang.t("Уставка пассажира"), car.passengerSetpointRaw, AIR + "12 (1)"),
                onOff(Lang.t("Синхронизация зон"), car.climateSyncEnabled, AIR + "25"),
                number(Lang.t("Ступень вентилятора"), car.climateFanLevel, 0, "", AIR + Lang.t("14 · выбранная ступень 1–8")));
    }

    private static Row setpoint(String label, Integer value, String source) {
        if (value == null || value < 0 || value > 32) return raw(label, value, source);
        double celsius = value == 31 ? 16 : value == 32 ? 32 : (33 + value) * 0.5;
        return number(label, celsius, 1, "°C", source + codeDetail(value));
    }

    private static Section heating(VehicleState car) {
        Equipment equipment = car.equipment;
        List<Row> rows = new ArrayList<Row>();
        if (equipment.hasFuelHeater) {
            rows.add(flag(Lang.t("Разрешение дизельного догрева"), car.heaterEnabled, Lang.t("Разрешён"), Lang.t("Запрещён"),
                    AIR + Lang.t("35 (-236) · разрешение запуска")));
            rows.add(flag(Lang.t("Ошибка дизельного подогревателя"), car.heaterError, Lang.t("Есть"), Lang.t("Нет"), AIR + "35 (-235)"));
            if (car.isReady()) {
                rows.add(code(Lang.t("Топливо подогревателя"), car.fuelLevel == null ? UNKNOWN : car.fuelLabel(),
                        car.fuelLevel, AIR + "35 (-231)"));
            }
            rows.add(raw(Lang.t("Рабочий код подогревателя"), car.heaterWorkRaw, INFO + Lang.t("13 (7) · коды расшифрованы частично")));
        }
        if (equipment.hasBatteryFuelHeating) {
            rows.add(flag(Lang.t("Дизельный нагрев батареи"), car.batteryFuelHeating, Lang.t("Активен"), Lang.t("Не активен"),
                    equipment.heatConfig == 0 ? INFO + Lang.t("13 (7) · рабочие коды 4/6") : AIR + "35 (-233)"));
        }
        if (equipment.hasBatteryPtcHeating) {
            rows.add(row(Lang.t("Сигнал нагрева PTC от BMS"), Boolean.TRUE.equals(car.batteryPtcHeating) ? Lang.t("Нагрев") : UNKNOWN,
                    INFO + "13 (8)" + codeDetail(car.ptcWorkRaw) + Lang.t(" · подтверждённый сигнал нагрева raw 1")));
            if (equipment.heatConfig == 1) {
                rows.add(flag(Lang.t("Флаг PTC батареи от климата"), car.batteryPtcClimateSignal, Lang.t("Активен"), Lang.t("Не активен"),
                        AIR + Lang.t("35 (-234) · сигнал термоуправления АКБ")));
            }
        }
        if (equipment.heatConfig == 1) {
            rows.add(flag(Lang.t("Охлаждение батареи"), car.batteryCooling, Lang.t("Активно"), Lang.t("Не активно"), AIR + "35 (-232)"));
        }
        return new Section(Lang.t("Термоуправление"), rows);
    }

    private static Section tires(VehicleState car) {
        List<Row> rows = new ArrayList<Row>();
        for (int i = 0; i < WHEELS.length; ++i) {
            rows.add(number(Lang.t(WHEELS[i]) + Lang.t(" · давление"), car.tirePressureKpa[i], 2, Lang.t("кПа"), INFO + "3 (" + i + ", 1)"));
            rows.add(number(Lang.t(WHEELS[i]) + Lang.t(" · температура"), car.tireTempC[i], 0, "°C", INFO + "3 (" + i + ", 0)"));
            rows.add(flag(Lang.t(WHEELS[i]) + Lang.t(" · связь"), car.tireCommunicationFault[i], Lang.t("Ошибка связи"), Lang.t("Связь есть"),
                    INFO + "3 (" + i + ", 4)"));
            rows.add(code(Lang.t(WHEELS[i]) + Lang.t(" · статус"), enumLabel(car.tirePressureWarning[i], TIRE_WARNINGS),
                    car.tirePressureWarning[i], INFO + "4 (" + i + ", 1)"));
        }
        return new Section(Lang.t("Шины · TPMS"), rows);
    }

    private static Section controls(Equipment equipment, QuickControlsState controls) {
        List<Row> rows = new ArrayList<Row>();
        if (equipment.hasAutoHold) rows.add(onOff("AUTO HOLD", controls == null ? null : controls.autoHoldEnabled, "yfcarsetup / 17"));
        if (equipment.hasCreep) rows.add(onOff(Lang.t("Ползущий режим"), controls == null ? null : controls.creepEnabled, "yfcarsetup / 15"));
        if (equipment.hasHdc) rows.add(onOff(Lang.t("Помощь при спуске"), controls == null ? null : controls.hdcEnabled, "yfcarsetup / 11"));
        return new Section(Lang.t("Штатные функции"), rows);
    }

    private static Section sources(VehicleState car) {
        return section(Lang.t("Источники"),
                row(Lang.t("Опрос автомобиля"), car.statusMessage,
                        Lang.t("Поля получены последовательным чтением. Возраст кэша MCU неизвестен.")),
                row(Lang.t("Комплектация"), Lang.t(car.equipment.source), Lang.t("Источник признаков наличия оборудования")),
                number(Lang.t("Метка опроса"), car.sampleElapsedMs > 0 ? car.sampleElapsedMs / 1000.0 : null, 1, Lang.t("с"),
                        Lang.t("Время от запуска ГУ · монотонные часы Android")));
    }

    private static Section section(String title, Row... rows) {
        return new Section(title, Arrays.asList(rows));
    }

    private static Row row(String label, String value, String detail) {
        return new Row(label, value == null || value.isEmpty() ? UNKNOWN : value, detail);
    }

    private static Row number(String label, Number value, int decimals, String unit, String detail) {
        return row(label, displayNumber(value, decimals, unit, false), detail);
    }

    private static Row estimate(String label, Number value, int decimals, String unit, String detail) {
        return row(label, displayNumber(value, decimals, unit, true), detail);
    }

    private static String displayNumber(Number value, int decimals, String unit, boolean estimate) {
        if (value == null) return UNKNOWN;
        double number = value.doubleValue();
        if (Double.isNaN(number) || Double.isInfinite(number)) return UNKNOWN;
        return (estimate ? "≈ " : "") + String.format(Lang.locale(), "%,." + decimals + "f", number)
                + (unit.isEmpty() ? "" : " " + unit);
    }

    private static Row flag(String label, Boolean value, String yes, String no, String detail) {
        return row(label, value == null ? UNKNOWN : value ? yes : no, detail);
    }

    private static Row onOff(String label, Boolean value, String detail) {
        return flag(label, value, Lang.t("Вкл."), Lang.t("Выкл."), detail);
    }

    private static Row raw(String label, Integer value, String detail) {
        return row(label, value == null ? UNKNOWN : "raw " + value, detail);
    }

    private static Row code(String label, String value, Integer raw, String source) {
        if (UNKNOWN.equals(value)) return raw(label, raw, source);
        return row(label, value, source + codeDetail(raw));
    }

    private static String codeDetail(Integer raw) { return raw == null ? "" : " · raw " + raw; }

    private static String enumLabel(Integer raw, String[] values) {
        return raw != null && raw >= 0 && raw < values.length ? Lang.t(values[raw]) : UNKNOWN;
    }
}
