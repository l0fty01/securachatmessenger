# SecuraChat для Windows

Готовый установщик `SecuraChat-1.0.9.exe` размещается в разделе **Releases**. Установщик включает среду Java.

## Собрать JAR

Установите JDK 21 и Maven. В папке `securachat-app` выполните:

```sh
mvn -B clean package
java -jar target/securachat.jar
```

## Собрать установщик

На Windows установите JDK 21, Maven и WiX Toolset 3. Откройте Git Bash в папке `securachat-app`, укажите `JAVA_HOME` и добавьте WiX в `PATH` или задайте `WIX_DIR`.

```sh
bash ./build-installer.sh 1.0.9
```

Файл появится в `target/installer`. Скрипт создаёт иконку из логотипа и использует постоянный идентификатор обновления SecuraChat.
