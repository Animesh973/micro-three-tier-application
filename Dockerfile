# Stage 1: Build the backend
FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /app

# Route Maven Central through Google's official mirror to avoid HTTP 429 rate limits in CI
RUN printf '%s\n' \
  '<settings xmlns="http://maven.apache.org/SETTINGS/1.0.0"' \
  '          xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"' \
  '          xsi:schemaLocation="http://maven.apache.org/SETTINGS/1.0.0 https://maven.apache.org/xsd/settings-1.0.0.xsd">' \
  '  <mirrors>' \
  '    <mirror>' \
  '      <id>gcs-maven-central-mirror</id>' \
  '      <name>Google Maven Central Mirror</name>' \
  '      <url>https://maven-central.storage-download.googleapis.com/maven2</url>' \
  '      <mirrorOf>central</mirrorOf>' \
  '    </mirror>' \
  '  </mirrors>' \
  '</settings>' > /tmp/maven-settings.xml

COPY pom.xml .
COPY src ./src

RUN set -eu; \
    for attempt in 1 2 3; do \
      if [ "$attempt" -eq 1 ]; then \
        echo "Maven build attempt $attempt using Google Maven Central mirror..."; \
        if mvn -B -ntp -s /tmp/maven-settings.xml -DskipTests package; then break; fi; \
      else \
        echo "Maven build attempt $attempt using default Maven Central..."; \
        find /root/.m2 -name '*.lastUpdated' -delete 2>/dev/null || true; \
        if mvn -B -ntp -U -Dmaven.wagon.http.retryHandler.count=3 -DskipTests package; then break; fi; \
      fi; \
      if [ "$attempt" -eq 3 ]; then exit 1; fi; \
      sleep 15; \
    done

# Stage 2: Run the application
FROM eclipse-temurin:21-jre
WORKDIR /app

RUN apt-get update && apt-get upgrade -y --no-install-recommends && apt-get install -y --no-install-recommends \
    tesseract-ocr \
    curl \
    && for lib in /usr/lib/*/libtesseract.so.[0-9]*; do \
         [ -e "$lib" ] || continue; \
         dir="$(dirname "$lib")"; \
         [ -e "$dir/libtesseract.so" ] || ln -s "$(basename "$lib")" "$dir/libtesseract.so"; \
         break; \
       done \
    && for lib in /usr/lib/*/libleptonica.so.[0-9]* /usr/lib/*/liblept.so.[0-9]*; do \
         [ -e "$lib" ] || continue; \
         dir="$(dirname "$lib")"; \
         base="$(basename "$lib")"; \
         [ -e "$dir/liblept.so" ] || ln -s "$base" "$dir/liblept.so"; \
         [ -e "$dir/libleptonica.so" ] || ln -s "$base" "$dir/libleptonica.so"; \
         break; \
       done \
    && ldconfig \
    && rm -f /usr/bin/pebble \
    && rm -rf /var/lib/apt/lists/* /var/lib/pebble

COPY --from=build /app/target/Veridox-0.0.1-SNAPSHOT.jar app.jar
COPY tessdata ./tessdata
ENV SERVER_PORT=8081

EXPOSE 8081
HEALTHCHECK --interval=30s --timeout=5s --start-period=90s --retries=3 \
  CMD curl -fsS http://127.0.0.1:8081/actuator/health || exit 1
ENTRYPOINT ["java", "-jar", "app.jar"]
