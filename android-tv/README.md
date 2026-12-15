# SingBox TV - Android TV App for Dynamic WARP Routing

Android TV приложение для Xiaomi Box S 3rd Gen (Google TV) с функцией динамической маршрутизации через Cloudflare WARP.

## Функциональность

- **Динамическая маршрутизация**: Адреса из удалённого списка → WARP, остальное → прямое соединение
- **Автообновление списка**: WorkManager обновляет список по расписанию (настраиваемый интервал, минимум 15 мин)
- **WARP регистрация**: Генерация ключей и регистрация в Cloudflare WARP одним нажатием
- **Без root**: Использует Android VpnService для создания TUN-интерфейса
- **TV-оптимизированный UI**: Управление пультом (D-pad), фокус, баннер для лончера
- **Логи**: Просмотр логов sing-box в реальном времени
- **Настройки**: URL списка, интервал обновления, статус WARP

## Архитектура

```
┌─────────────────────────────────────────────────────────────┐
│                      Android TV App                         │
├─────────────────────────────────────────────────────────────┤
│  MainActivity (Compose TV)                                  │
│  ├── MainScreen: Статус, управление VPN, кнопки действий   │
│  ├── SettingsScreen: URL списка, интервал, WARP регистрация│
│  └── LogScreen: Логи sing-box в реальном времени           │
├─────────────────────────────────────────────────────────────┤
│  SingBoxVpnService (VpnService)                             │
│  ├── Создаёт TUN интерфейс (ParcelFileDescriptor)          │
│  ├── Запускает sing-box binary с конфигурацией             │
│  ├── Передаёт fd через SINGBOX_TUN_FD                      │
│  └── BroadcastReceiver для горячей перезагрузки конфига    │
├─────────────────────────────────────────────────────────────┤
│  SingBoxRunner                                              │
│  ├── Извлекает binary из assets                            │
│  ├── Генерирует JSON конфиг для sing-box                   │
│  └── Управляет процессом sing-box                          │
├─────────────────────────────────────────────────────────────┤
│  RouteListLoader                                            │
│  ├── Скачивает список адресов (HTTP)                       │
│  ├── Парсит домены/IP/CIDR                                 │
│  └── Генерирует PlainRuleSet (source format) для sing-box  │
├─────────────────────────────────────────────────────────────┤
│  WarpClient                                                 │
│  ├── Генерирует X25519 ключевую пару                       │
│  ├── Регистрируется в Cloudflare API                       │
│  └── Сохраняет ключи в DataStore                           │
├─────────────────────────────────────────────────────────────┤
│  RefreshListWorker (WorkManager)                            │
│  └── Периодически обновляет список и перезагружает конфиг  │
└─────────────────────────────────────────────────────────────┘
```

## Сборка sing-box для Android ARM32 (armv7a)

Xiaomi Box S 3rd Gen использует архитектуру ARM32 (armv7a). 

### Требования
- Android NDK r26+
- Go 1.22+
- sing-box исходники (подмодуль или отдельно)

### Сборка

```bash
# Используя скрипт из корня проекта
cd /home/cyberg0d/Projects/singbox
./build_singbox_android.sh ~/Android/Sdk/ndk/26.1.10909125
```

Скрипт соберёт:
- `android-tv/app/src/main/assets/singbox` (ARM32 - основной)
- `android-tv/app/src/main/assets/singbox_arm` (ARM32)
- `android-tv/app/src/main/assets/singbox_arm64` (ARM64 - для совместимости)

### Ручная сборка

```bash
export NDK_ROOT=~/Android/Sdk/ndk/26.1.10909125
export TOOLCHAIN=$NDK_ROOT/toolchains/llvm/prebuilt/linux-x86_64
export CC=$TOOLCHAIN/bin/armv7a-linux-androideabi21-clang
export CXX=$TOOLCHAIN/bin/armv7a-linux-androideabi21-clang++

cd /home/cyberg0d/Projects/singbox
GOOS=android GOARCH=arm GOARM=7 CGO_ENABLED=1 \
  go build -tags with_cloudflared -o android-tv/app/src/main/assets/singbox ./cmd/sing-box
```

**Важно**: Тег `with_cloudflared` включает поддержку Cloudflare WARP.

## Сборка Android TV приложения

### В Android Studio
1. Откройте папку `android-tv`
2. Дождитесь синхронизации Gradle
3. Build → Build Bundle(s) / APK(s) → Build APK(s)

### Через командную строку
```bash
cd /home/cyberg0d/Projects/singbox/android-tv
./gradlew assembleDebug
# или для release
./gradlew assembleRelease
```

APK будет в `app/build/outputs/apk/debug/app-debug.apk`

## Установка на Xiaomi Box S 3rd Gen

### Через ADB
```bash
adb install -r app-debug.apk
```

### Через USB
1. Включите "Отладка по USB" в настройках разработчика
2. Скопируйте APK на флешку
3. Установите через файловый менеджер на приставке

## Настройка

1. **Запустите приложение** - появится на главном экране Google TV
2. **Зарегистрируйте WARP ключ** - кнопка "Зарегистрировать WARP ключ"
3. **Укажите URL списка** - в настройках введите ссылку на текстовый файл
4. **Настройте интервал** - как часто проверять обновления (мин. 15 мин)
5. **Нажмите "Включить"** - система запросит разрешение VPN
6. **Разрешите VPN** - в системном диалоге нажмите "Разрешить"

## Формат списка адресов

Текстовый файл, одна запись на строку:
```
# Комментарии игнорируются
example.com
192.168.1.0/24
10.0.0.1
2001:db8::/32
# Пустые строки игнорируются
```

Поддерживаемые форматы:
- Домены: `example.com`, `sub.example.com`
- IPv4: `192.168.1.1` (автоматически `/32`)
- IPv4 CIDR: `192.168.1.0/24`
- IPv6: `2001:db8::1` (автоматически `/128`)
- IPv6 CIDR: `2001:db8::/32`

## Логика маршрутизации

```
Входящий трафик → VpnService TUN → sing-box inbound(tun)
                                                      │
                    ┌─────────────────────────────────┘
                    ▼
            ┌───────────────┐
            │  Route Rules  │
            └───────────────┘
                    │
        ┌───────────┴───────────┐
        ▼                       ▼
   Адрес в списке           Адрес НЕ в списке
        │                       │
        ▼                       ▼
   Outbound: WARP         Outbound: Direct
   (WireGuard)                  │
        │                       │
        └───────────┬───────────┘
                    ▼
              Исходящий трафик
```

- Если список **пуст** или **не загружен** → весь трафик идёт прямо (Direct)
- Если в списке **есть адреса** → трафик к ним идёт через WARP, остальное — прямо
- Обновление списка происходит в фоне через WorkManager

## Отладка

### Просмотр логов
1. В приложении: кнопка "Логи" на главном экране
2. Через ADB:
```bash
adb logcat -s SingBoxTV
adb shell cat /data/data/com.singboxtv.app/files/singbox.log
```

### Частые проблемы

**"Бинарник sing-box не найден"**
- Убедитесь, что `singbox` есть в `app/src/main/assets/`
- Проверьте архитектуру: `file singbox` должен показать `ELF 32-bit LSB executable, ARM`

**VPN не запускается**
- Проверьте разрешение: Настройки → Приложения → SingBox TV → Разрешения → VPN
- Логи: `adb logcat -s SingBoxVpnService`

**WARP не регистрируется**
- Проверьте интернет на приставке
- Логи: `adb logcat -s WarpClient`

**Список не обновляется**
- Проверьте URL в настройках (должен выдавать plain text)
- Проверьте WorkManager: `adb shell dumpsys jobscheduler | grep singboxtv`

## Структура проекта

```
android-tv/
├── app/
│   ├── src/main/
│   │   ├── java/com/singboxtv/app/
│   │   │   ├── model/          # AppConfig, RouteEntry, SingBoxConfig
│   │   │   ├── network/        # RouteListLoader, WarpClient, JsonUtils
│   │   │   ├── service/        # SingBoxVpnService, SingBoxRunner, NotificationHelper, RefreshListWorker
│   │   │   ├── ui/
│   │   │   │   ├── theme/      # Colors, Typography, FocusCard, FocusButton
│   │   │   │   ├── screen/     # LogScreen
│   │   │   │   ├── MainActivity.kt
│   │   │   │   ├── MainScreen.kt
│   │   │   │   ├── SettingsScreen.kt
│   │   │   │   └── nav/        # Routes
│   │   │   └── Application.kt  # (если нужно)
│   │   ├── res/
│   │   │   ├── drawable/       # banner.xml, ic_launcher.xml
│   │   │   ├── mipmap-*/       # launcher icons
│   │   │   └── values/         # strings.xml, colors.xml, themes.xml
│   │   └── AndroidManifest.xml
│   ├── build.gradle.kts
│   └── proguard-rules.pro
├── build.gradle.kts
├── settings.gradle.kts
├── gradle.properties
└── gradle/libs.versions.toml
```

## Зависимости

- **Compose BOM 2024.10.00** + Material3 + TV Material/Foundation
- **Navigation Compose** для навигации
- **DataStore Preferences** для настроек
- **WorkManager** для фоновых задач
- **OkHttp** для HTTP запросов
- **Kotlinx Serialization** для JSON

## Лицензия

GPL v3 (как sing-box)

## Полезные ссылки

- [sing-box](https://github.com/SagerNet/sing-box) - ядро прокси
- [sing-box-for-android](https://github.com/SagerNet/sing-box-for-android) - референс реализация
- [Cloudflare WARP API](https://github.com/cloudflare/cloudflare-go) - регистрация ключей
- [Android TV App Development](https://developer.android.com/tv) - гайд по TV приложениям