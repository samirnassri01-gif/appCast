@rem Gradle launcher for Single App Cast (Windows).
@rem Small equivalent of the standard wrapper script: find a JVM, hand over to
@rem gradle/wrapper/gradle-wrapper.jar. Run `gradle wrapper --gradle-version 8.9`
@rem to replace it with Gradle's own generated version.

@if "%DEBUG%"=="" @echo off
setlocal

set APP_HOME=%~dp0
if "%APP_HOME:~-1%"=="\" set APP_HOME=%APP_HOME:~0,-1%
set CLASSPATH=%APP_HOME%\gradle\wrapper\gradle-wrapper.jar

if not exist "%CLASSPATH%" (
    echo ERROR: gradle\wrapper\gradle-wrapper.jar is missing. 1>&2
    echo        Restore it with: gradle wrapper --gradle-version 8.9 1>&2
    exit /b 1
)

if defined JAVA_HOME (
    set "JAVACMD=%JAVA_HOME%\bin\java.exe"
) else (
    set "JAVACMD=java.exe"
)

"%JAVACMD%" -version >NUL 2>&1
if errorlevel 1 (
    echo ERROR: no Java found. Install JDK 17 and set JAVA_HOME. 1>&2
    exit /b 1
)

"%JAVACMD%" -Dorg.gradle.appname=gradlew -Xmx2048m -Dfile.encoding=UTF-8 %JAVA_OPTS% %GRADLE_OPTS% -classpath "%CLASSPATH%" org.gradle.wrapper.GradleWrapperMain %*

endlocal
