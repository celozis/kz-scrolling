package io.github.celozis.kzscrolling;

import java.util.Locale;

final class CalibrationLabels {
    static String number(float value) { return String.format(Locale.getDefault(), "%.1f", value); }
    static String signed(float value) { return String.format(Locale.getDefault(), "%+.1f", value); }
    static String pct(float probability) { return Float.isFinite(probability) ? Math.round(probability * 100f) + "%" : "—"; }

    static String move(GestureMap.Move move) {
        return switch (move) {
            case UP -> "наклон вверх";
            case DOWN -> "наклон вниз";
            case LEFT -> "поворот влево";
            case RIGHT -> "поворот вправо";
        };
    }

    static String action(ControlSession.Action action) {
        return switch (action) {
            case NEXT_SHORT -> "Следующий ролик";
            case TOGGLE_LIKE -> "Переключить лайк";
            case OPEN_COMMENTS -> "Открыть комментарии";
            case CLOSE_COMMENTS -> "Закрыть панель";
            case OPEN_SHARE -> "Открыть меню «Поделиться»";
            case REPOST -> "Репост (в лентах пока отключён)";
        };
    }
    static String stage(ControlSession.Stage stage) {
        if (stage == null) return "нет данных";
        return switch (stage) {
            case NO_SCREEN -> "поддерживаемая лента или панель не распознана";
            case NO_POSE -> "нет пригодной позы";
            case CALIBRATING -> "ожидается стабильная нейтраль";
            case READY -> "готово: ждём жест";
            case RECENTER -> "верните голову к нейтрали перед следующим жестом";
            case HOLD -> "удержите лёгкий наклон ещё немного";
            case WRONG_DIRECTION -> "поворот мешает распознать вертикальный наклон";
            case WRONG_SCREEN -> "жест не действует на этом экране";
            case SCROLL -> "прокрутка активна";
            case TRIGGER -> "порог пройден: жест распознан";
        };
    }
    static String tracking(FacePipeline.Tracking data) {
        if (data == null) return "нет наблюдения";
        return switch (data) {
            case ONE_FACE -> "одно лицо";
            case NO_FACE -> "лицо не найдено";
            case MULTIPLE_FACES -> "в кадре несколько лиц";
            case ANGLE -> "слишком сильный поворот или наклон головы вбок";
            case NO_IMAGE -> "кадр недоступен";
        };
    }
    static String screen(ControlSession.Screen screen) {
        if (screen == null) return "нет данных";
        return switch (screen) {
            case FEED -> "лента";
            case COMMENTS -> "комментарии";
            case SHARE -> "меню «Поделиться»";
            case OTHER -> "не распознан";
        };
    }
    static String liveCamera(LiveDiagnostics.Camera state) {
        return switch (state) {
            case IDLE -> "сеанс ещё не запускался в этом процессе";
            case NO_PERMISSION -> "нет разрешения камеры";
            case NO_NOTIFICATIONS -> "нет разрешения уведомлений";
            case NO_ACCESSIBILITY -> "служба специальных возможностей отключена";
            case BUSY -> "камера занята";
            case OPENING -> "камера открывалась";
            case BOUND -> "камера подключена";
            case ERROR -> "ошибка камеры или обработки";
        };
    }
    static String neutral(ControlSession.NeutralSource source) {
        return switch (source) {
            case AUTOMATIC -> "Обычная калибровка нейтрали в ленте";
            case PREVIEW_PENDING -> "Ждём возврата в позу из калибровки";
            case PREVIEW -> "Нейтраль из калибровки";
            case ADJUSTED -> "Нейтраль немного подстроена под текущую позу";
        };
    }

    static String inputDrop(LiveDiagnostics.InputDrop drop) {
        return switch (drop) {
            case NONE -> "Свежий кадр принят";
            case UNSUPPORTED_SCREEN -> "Лента или нужная панель не распознана";
            case SCREEN_CHANGED -> "Кадр пропущен: экран изменился";
            case LATE -> "Кадр пропущен: обработка заняла слишком долго";
            case ROTATION -> "Кадр пропущен: изменился поворот экрана";
        };
    }

    static String dispatch(LiveDiagnostics.Dispatch state) {
        return switch (state) {
            case NONE -> "нет действий";
            case RECOGNIZED -> "распознано; отправка не подтверждена";
            case SENT -> "действие отправлено";
            case NO_TARGET -> "кнопка не найдена или действие недоступно";
            case REJECTED -> "экран изменился или Android отменил действие";
        };
    }
}
