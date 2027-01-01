[AirServer](../) / Android TV

# AirServer TV

На телевизоре можно увидеть температуру процессора, остаток места на дисках и время последнего бэкапа. Крупные показатели читаются с дивана. Стрелки на пульте переводят фокус между карточками, OK открывает подробности.

[Демоверсия APK](https://github.com/finderian/AirServer/releases/tag/tv-demo-v1.2) · [Код приложения](android/app/src/main/java/ru/airserver/tv/) · [Сбор показателей](telemetry.py)

| Модуль | Пульс | Контур |
|:---:|:---:|:---:|
| ![Диски и корпус устройства](android/app/src/main/assets/samples/device.jpg) | ![Сводка и графики](android/app/src/main/assets/samples/pulse.jpg) | ![Схема связей](android/app/src/main/assets/samples/circuit.jpg) |

*Макеты тем с условными показаниями. В демоверсии используется один [тестовый снимок](android/app/src/main/assets/sample.json) с AirRouter в резерве.*

## От сетевого счётчика до графика

На сервере Python читает накопленные байты из `/sys/class/net` и время процессора из `/proc/stat`. Для скорости нужны два замера. Например, прирост на 250 000 байт за две секунды даёт 1 Мбит/с. При сбросе счётчика замер пропускается.

[telemetry.py](telemetry.py) повторяет этот расчёт. В Linux запустите из каталога `tv` команду `python3 telemetry.py lo`. Для измерения трафика физического интерфейса замените `lo` на его имя. В строке `series` пять значений в порядке CPU (%), температура (°C), память (%), приём и передача (Мбит/с). Если датчика нет, температура равна `null`.

В рабочей системе сборщик обновляет снимок примерно раз в секунду, а состояние дисков опрашивает реже. [LiveLink.kt](android/app/src/main/java/ru/airserver/tv/LiveLink.kt) получает поток данных. [Snapshot.kt](android/app/src/main/java/ru/airserver/tv/Snapshot.kt) разделяет ряд на пять графиков, [LivePlot.kt](android/app/src/main/java/ru/airserver/tv/LivePlot.kt) строит линии на Canvas. При постоянном значении линия проходит по середине области графика.

## Собрать демоверсию

В [MainActivity.kt](android/app/src/main/java/ru/airserver/tv/MainActivity.kt) источник данных заменён локальным JSON. В манифесте нет разрешения на интернет. Сопряжение, список клиентов, удалённые файлы и команды сервера недоступны. Выбор HDMI зависит от аппаратной поддержки телевизора.

Для Windows x64 нужны PowerShell 7.2+, JDK 17+ и curl. Из корня репозитория выполните

```powershell
./tv/android/build-local.ps1 -PrepareTools
```

[Сценарий сборки](android/build-local.ps1) сверяет контрольные суммы инструментов, компилирует Kotlin, создаёт отдельный ключ демоверсии в LocalAppData и проверяет подпись APK. Повторный запуск можно выполнить без `-PrepareTools`. Результат появится в `tv/release/AirServer-TV-Demo.apk`. Пакет `ru.airserver.tv.demo` предназначен для Android 9+.

[Лицензии шрифтов](android/app/src/main/assets/fonts-license.txt) · [Лицензии иконок](android/app/src/main/assets/icons-license.txt)
