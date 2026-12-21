@echo off
REM ============================================================================================================
REM  Centro Conectado - demo del Asistente de la Biblioteca
REM  Levanta PostgreSQL con pgvector (Docker, puerto 5433), el backend (perfil postgres) y el frontend (Next.js),
REM  y abre el navegador. Cada servidor queda en su propia ventana: cerrala para detenerlo.
REM  Uso:   INICIAR-DEMO.cmd            (compila solo lo que falta)
REM         INICIAR-DEMO.cmd compilar   (vuelve a compilar backend y frontend)
REM  Requisitos: Docker Desktop encendido, Java 21, Maven, Node.js 20 o superior y backend\.env (ver README).
REM ============================================================================================================
setlocal EnableExtensions
chcp 65001 >nul
cd /d "%~dp0"
title Centro Conectado - demo del asistente

REM ----- Configuracion -----
if not defined DB_PUERTO_HOST set "DB_PUERTO_HOST=5433"
set "CONTENEDOR=centro-conectado-db"
set "JAR=target\centro-conectado-api-0.1.0.jar"
set "SPRING_PROFILES_ACTIVE=postgres"
REM DB_NOMBRE: base de la demo dentro del contenedor. La vigente es centro_conectado_paso3 (sembrada con el modelo
REM del paso 3: 20 áreas, terapista, docencia, Agenda y Valores). La anterior, centro_conectado, queda intacta para
REM volver atrás:   set DB_NOMBRE=centro_conectado   antes de correr este script. Si la base no existe, se crea vacía
REM y el backend la llena con el seed al arrancar (la primera vez vectoriza los documentos con Gemini).
if not defined DB_NOMBRE set "DB_NOMBRE=centro_conectado_paso3"
echo %DB_NOMBRE%| findstr /r /x "[a-z0-9_]*" >nul || goto :nombre_invalido
set "DB_URL=jdbc:postgresql://localhost:%DB_PUERTO_HOST%/%DB_NOMBRE%"
REM OPCIONES_JAVA: opciones extra para la JVM del backend (vacía por defecto).
REM OPCIONAL: solo si tu antivirus inspecciona HTTPS (por ejemplo, Avast o AVG con "Escaneo HTTPS"). El antivirus
REM reemplaza el certificado de Google por uno propio; Windows confia en el, pero Java no, y las llamadas a Gemini
REM fallan con un error de TLS. Esta opcion hace que Java use los certificados de Windows. Va solo en este script:
REM nunca en application.yml ni en el codigo. Para activarla, borra el "REM " de la linea de abajo.
REM set "OPCIONES_JAVA=-Djavax.net.ssl.trustStoreType=Windows-ROOT"

set "COMPILAR=0"
if /i "%~1"=="compilar" set "COMPILAR=1"

echo.
echo  Centro Conectado - demo del asistente de la biblioteca
echo  ======================================================
echo.

REM ----- 1. Requisitos -----
echo [1/6] Revisando requisitos...
if not exist "backend\.env" goto :sin_env
where docker >nul 2>&1 || goto :sin_docker
where java >nul 2>&1 || goto :sin_java
where npm >nul 2>&1 || goto :sin_node
where curl.exe >nul 2>&1 || goto :sin_curl
docker info >nul 2>&1 || goto :docker_apagado

REM ¿Quién ocupa el puerto de la base? Si es nuestro contenedor, bien. Si es otro (por ejemplo rag-db) u otro
REM programa, se corta acá con un mensaje claro en vez de fallar más adelante.
set "OCUPA="
for /f "tokens=1" %%n in ('docker ps --format "{{.Names}} {{.Ports}}" ^| findstr /c:":%DB_PUERTO_HOST%->"') do set "OCUPA=%%n"
if defined OCUPA if /i not "%OCUPA%"=="%CONTENEDOR%" goto :puerto_contenedor
if not defined OCUPA netstat -ano | findstr /r /c:":%DB_PUERTO_HOST% .*LISTENING" >nul && goto :puerto_ocupado
netstat -ano | findstr /r /c:":8080 .*LISTENING" >nul && goto :puerto_backend
netstat -ano | findstr /r /c:":3000 .*LISTENING" >nul && goto :puerto_frontend
echo        OK
echo.

REM ----- 2. Base de datos -----
echo [2/6] Levantando PostgreSQL con pgvector en el puerto %DB_PUERTO_HOST% (Docker)...
docker compose -f backend\docker-compose.yml up -d
if errorlevel 1 goto :error_compose
set /a INTENTOS=0
:esperar_base
set /a INTENTOS+=1
set "SALUD="
for /f "delims=" %%s in ('docker inspect -f "{{.State.Health.Status}}" %CONTENEDOR% 2^>nul') do set "SALUD=%%s"
if /i "%SALUD%"=="healthy" (
    powershell -NoProfile -Command "try { $c = New-Object Net.Sockets.TcpClient; $c.Connect('localhost', %DB_PUERTO_HOST%); $c.Close(); exit 0 } catch { exit 1 }" >nul 2>&1 && goto :base_lista
)
if %INTENTOS% geq 60 goto :base_no_responde
ping -n 3 127.0.0.1 >nul
goto :esperar_base
:base_lista
echo        La base responde en localhost:%DB_PUERTO_HOST%
REM Crea la base de la demo si falta (nunca borra ni vacía una existente).
set "EXISTE="
for /f %%e in ('docker exec %CONTENEDOR% psql -U centro -d postgres -tAc "select 1 from pg_database where datname = '%DB_NOMBRE%'" 2^>nul') do set "EXISTE=%%e"
if not "%EXISTE%"=="1" (
    echo        Creando la base %DB_NOMBRE% ^(el seed la llena al arrancar el backend^)...
    docker exec %CONTENEDOR% createdb -U centro %DB_NOMBRE%
    if errorlevel 1 goto :error_crear_base
    REM Solo en esta corrida: la base está vacía y hay que sembrarla, aunque la configuración del backend apague el
    REM seed (la variable de entorno tiene prioridad). En las corridas siguientes manda esa configuración.
    set "APP_SEED=true"
)
echo        Base de la demo: %DB_NOMBRE%
echo.

REM ----- 3. Backend: compilar si hace falta -----
echo [3/6] Backend...
if "%COMPILAR%"=="1" goto :compilar_backend
if exist "backend\%JAR%" goto :backend_compilado
:compilar_backend
where mvn >nul 2>&1 || goto :sin_maven
echo        Compilando (la primera vez tarda unos minutos)...
pushd backend
call mvn -q -B -DskipTests package
if errorlevel 1 (
    popd
    goto :error_compilar_backend
)
popd
:backend_compilado

REM ----- 4. Backend: arrancar y esperar el seed -----
echo [4/6] Arrancando el backend (ventana "Centro Conectado - backend")...
REM Secreto de los JWT: si no viene del entorno, se genera uno al azar para esta corrida (nunca se muestra ni se
REM guarda). La variable de entorno tiene prioridad sobre backend\.env, así que una línea "JWT_SECRET=" vacía o corta
REM en ese archivo no impide arrancar la demo. Efecto: al reiniciar la demo hay que volver a iniciar sesión.
if not defined JWT_SECRET for /f "delims=" %%k in ('powershell -NoProfile -Command "$b = New-Object byte[] 48; [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b); [Convert]::ToBase64String($b)"') do set "JWT_SECRET=%%k"
if not defined JWT_SECRET goto :sin_secreto
REM La ventana del backend crea este archivo si Java termina (el backend no termina solo): así un error al arrancar
REM se avisa enseguida en vez de esperar los 3 minutos.
set "MARCA_BACKEND=backend\target\demo-backend-cerrado.txt"
if exist "%MARCA_BACKEND%" del "%MARCA_BACKEND%"
start "Centro Conectado - backend" /D "%~dp0backend" cmd /k "java %OPCIONES_JAVA% -jar %JAR% & type nul > target\demo-backend-cerrado.txt"
REM El frontend no necesita el secreto: no lo hereda.
set "JWT_SECRET="
set /a INTENTOS=0
:esperar_backend
set /a INTENTOS+=1
set "CODIGO="
REM readiness pasa a UP recién cuando terminó el seed de demo (no se reintenta el login: bloquearía al usuario).
for /f %%c in ('curl.exe -s -o nul -w "%%{http_code}" http://localhost:8080/actuator/health/readiness 2^>nul') do set "CODIGO=%%c"
if "%CODIGO%"=="200" goto :backend_listo
if exist "%MARCA_BACKEND%" goto :backend_cerrado
if %INTENTOS% geq 90 goto :backend_no_responde
ping -n 3 127.0.0.1 >nul
goto :esperar_backend
:backend_listo
echo        Backend listo en http://localhost:8080 (Swagger: http://localhost:8080/swagger-ui.html)
echo        La primera vez indexa los documentos con Gemini: puede tardar unos segundos más en responder.
echo.

REM ----- 5. Frontend -----
echo [5/6] Frontend...
if not exist "frontend-next\node_modules" (
    echo        Instalando dependencias...
    pushd frontend-next
    call npm ci
    if errorlevel 1 (
        popd
        goto :error_frontend
    )
    popd
)
if "%COMPILAR%"=="1" goto :compilar_frontend
if exist "frontend-next\.next\BUILD_ID" goto :frontend_compilado
:compilar_frontend
echo        Compilando...
REM .next es salida de compilacion. Se borra antes de compilar: dentro de OneDrive, la sincronizacion puede dejar
REM archivos de una compilacion anterior que Next no puede reemplazar (error EPERM).
if exist "frontend-next\.next" rmdir /s /q "frontend-next\.next"
pushd frontend-next
call npm run build
if errorlevel 1 (
    popd
    goto :error_frontend
)
popd
:frontend_compilado
REM Selector de usuarios de prueba en el login: solo con MODO_DEMO=true (apagado por defecto).
if not defined MODO_DEMO set "MODO_DEMO=true"
set "MARCA_FRONTEND=frontend-next\.next\demo-frontend-cerrado.txt"
if exist "%MARCA_FRONTEND%" del "%MARCA_FRONTEND%"
start "Centro Conectado - frontend" /D "%~dp0frontend-next" cmd /k "npm run start & type nul > .next\demo-frontend-cerrado.txt"
set /a INTENTOS=0
:esperar_frontend
set /a INTENTOS+=1
set "CODIGO="
for /f %%c in ('curl.exe -s -o nul -w "%%{http_code}" http://localhost:3000/login 2^>nul') do set "CODIGO=%%c"
if "%CODIGO%"=="200" goto :frontend_listo
if exist "%MARCA_FRONTEND%" goto :frontend_cerrado
if %INTENTOS% geq 60 goto :frontend_no_responde
ping -n 3 127.0.0.1 >nul
goto :esperar_frontend
:frontend_listo

REM ----- 6. Listo -----
echo [6/6] Abriendo http://localhost:3000
start "" http://localhost:3000
echo.
echo  Usuarios de demo (contraseña para todos: Centro2026!):
echo    terapista, referente.neuro    Neurorehabilitación Adultos
echo    kinesio, referente.trauma     Traumatología
echo    maestranza, referente.mae     Mantenimiento
echo    administracion                Administración
echo    docencia                      DICAD, publica capacitaciones
echo    ingresante                    primer ingreso: confirma su área
echo    direccion, comunicacion       ven todo
echo.
echo  El asistente está en Biblioteca. Documentos ficticios: nunca escribas datos de pacientes.
echo  Para detener: cerrá las ventanas del backend y del frontend, y después:
echo    docker compose -f backend\docker-compose.yml stop
echo.
exit /b 0

REM ----- Errores -----
:sin_env
echo.
echo  ERROR: falta backend\.env
echo  Copiá backend\.env.example como backend\.env y completá GEMINI_API_KEY con la key de tu proyecto de
echo  Google AI Studio. El archivo está en .gitignore: nunca se sube.
goto :fallo
:sin_docker
echo.
echo  ERROR: no se encontró Docker. Instalá Docker Desktop: https://www.docker.com/products/docker-desktop/
goto :fallo
:docker_apagado
echo.
echo  ERROR: Docker está instalado pero no responde. Abrí Docker Desktop, esperá a que diga "Engine running"
echo  y volvé a correr este script.
goto :fallo
:sin_java
echo.
echo  ERROR: no se encontró Java. Hace falta Java 21 (por ejemplo, Eclipse Temurin 21).
goto :fallo
:sin_maven
echo.
echo  ERROR: no se encontró Maven (mvn) y hay que compilar el backend. Instalá Maven 3.9 o superior.
goto :fallo
:sin_node
echo.
echo  ERROR: no se encontró Node.js (npm). Hace falta Node.js 20 o superior.
goto :fallo
:sin_curl
echo.
echo  ERROR: no se encontró curl.exe (viene con Windows 10 y 11).
goto :fallo
:puerto_contenedor
echo.
echo  ERROR: el puerto %DB_PUERTO_HOST% lo está usando otro contenedor de Docker: "%OCUPA%".
echo  Detenelo con:   docker stop %OCUPA%
echo  o usá otro puerto para la demo:   set DB_PUERTO_HOST=5434   y volvé a correr este script.
goto :fallo
:puerto_ocupado
echo.
echo  ERROR: el puerto %DB_PUERTO_HOST% está ocupado por otro programa (¿un PostgreSQL instalado?).
echo  Liberalo o usá otro puerto:   set DB_PUERTO_HOST=5434   y volvé a correr este script.
goto :fallo
:puerto_backend
echo.
echo  ERROR: el puerto 8080 (backend) ya está en uso. ¿Quedó abierta la ventana de una demo anterior?
goto :fallo
:puerto_frontend
echo.
echo  ERROR: el puerto 3000 (frontend) ya está en uso. ¿Quedó abierta la ventana de una demo anterior?
goto :fallo
:error_compose
echo.
echo  ERROR: docker compose no pudo levantar la base. Revisá los mensajes de arriba.
goto :fallo
:base_no_responde
echo.
echo  ERROR: la base no respondió en localhost:%DB_PUERTO_HOST% en 2 minutos. Mirá:  docker logs %CONTENEDOR%
goto :fallo
:nombre_invalido
echo.
echo  ERROR: DB_NOMBRE solo admite minúsculas, números y guion bajo (valor actual: "%DB_NOMBRE%").
goto :fallo
:error_crear_base
echo.
echo  ERROR: no se pudo crear la base %DB_NOMBRE% en el contenedor %CONTENEDOR%. Mirá:  docker logs %CONTENEDOR%
goto :fallo
:error_compilar_backend
echo.
echo  ERROR: no compiló el backend. Revisá los mensajes de Maven de arriba.
goto :fallo
:sin_secreto
echo.
echo  ERROR: no se pudo generar el secreto de los JWT con PowerShell. Definí JWT_SECRET en el entorno
echo  (base64, mínimo 32 bytes) y volvé a correr este script.
goto :fallo
:backend_cerrado
echo.
echo  ERROR: el backend se cerró al arrancar. El motivo está en la ventana "Centro Conectado - backend".
goto :fallo
:backend_no_responde
echo.
echo  ERROR: el backend no quedó listo en 3 minutos. Mirá la ventana "Centro Conectado - backend".
goto :fallo
:frontend_cerrado
echo.
echo  ERROR: el frontend se cerró al arrancar. El motivo está en la ventana "Centro Conectado - frontend".
goto :fallo
:error_frontend
echo.
echo  ERROR: no se pudo preparar el frontend. Revisá los mensajes de npm de arriba.
goto :fallo
:frontend_no_responde
echo.
echo  ERROR: el frontend no respondió en 2 minutos. Mirá la ventana "Centro Conectado - frontend".
goto :fallo
:fallo
echo.
exit /b 1
