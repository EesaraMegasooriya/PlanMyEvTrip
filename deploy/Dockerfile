# Runs an already built release. deploy/make-release.sh puts app.jar, web/ and data/ next to this file.
FROM eclipse-temurin:21-jre
RUN useradd --system --uid 10001 app && mkdir -p /app/state && chown app /app/state
WORKDIR /app
COPY app.jar ./
COPY web ./web
COPY data ./data
USER app
ENV APP_ADDRESS=0.0.0.0 APP_DATA_DIR=/app/data APP_WEB_DIR=/app/web APP_STATE_DIR=/app/state
EXPOSE 8080
CMD ["java", "-XX:MaxRAMPercentage=70", "-jar", "app.jar"]
