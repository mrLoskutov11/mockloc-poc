# MockLoc POC

Лёгкое (без зависимостей, < 100 КБ APK) Android-приложение для подмены GPS-координат устройства через механизм **mock location providers**. Написано на чистом Java без AndroidX/Compose.

Назначение: тестирование поведения приложений при смене геолокации, отладка гео-функций, демонстрация механики `LocationManager.addTestProvider` / `setTestProviderLocation`.

## Возможности

- Поиск города/места (встроенный `Geocoder`, любой язык ввода) + автостарт подмены по найденной точке.
- Интерактивная миникарта (OSM-тайлы, без API-ключей и зависимостей): тап выбирает точку, перетаскивание двигает карту, щипок и двойной тап меняют масштаб. Выбранная точка подставляется в поля, подмена включается кнопкой **START MOCK**.
- Ручной ввод широты/долготы.
- Foreground service (`foregroundServiceType="location"`) с уведомлением и текущими координатами.
- Подмена сразу трёх провайдеров: `gps`, `network` и `fused` (последнее важно: GMS FusedLocationProviderClient фильтрует мок-локации из gps/network, поэтому `fused` мокается напрямую через LocationManager).
- ADB-режим:

```bash
# поиск по городу
adb shell am start -n com.poc.mockloc/.MainActivity --es city Москва

# явные координаты + автостарт
adb shell am start -n com.poc.mockloc/.MainActivity --es lat 55.7539 --es lon 37.6208 --ez auto true
```

## Сборка

Требуется Android SDK (compileSdk 35, build-tools 35.0.0), JDK 17+.

```bash
gradle assembleDebug
adb install app/build/outputs/apk/debug/app-debug.apk
```

## Запуск

1. Включить режим разработчика → Developer options → **Select mock location app** → MockLoc POC (или через adb: `adb shell appops set com.poc.mockloc android:mock_location allow`).
2. Открыть приложение, выдать разрешение на геолокацию.
3. Ввести город → **SEARCH & START**.

Проверка: `adb shell dumpsys location | grep "last location"` — координаты с флагом `mock`.

## Структура

```
app/src/main/java/com/poc/mockloc/
├── MainActivity.java   # UI, поиск, runtime permissions, adb-экстры
├── MockLocService.java # FGS: addTestProvider + setTestProviderLocation (1 Гц)
└── MiniMapView.java    # миникарта из OSM-тайлов, выбор точки тапом
```

## Дисклеймер

Инструмент для **авторизованного тестирования и образовательных целей**. Не используйте для обмана гео-сервисов, игр, приложений доставки или иных систем — это может нарушать их условия использования и местное законодательство. Ответственность за использование лежит на пользователе.

## Лицензия

MIT
