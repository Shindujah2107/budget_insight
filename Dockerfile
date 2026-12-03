FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn dependency:go-offline -B
COPY src ./src
RUN mvn clean package -DskipTests -B

# Unpack the jar and record a class-data-sharing (CDS) archive from one training start that stops
# right after the context is refreshed (no database needed): later starts load classes from it,
# which shortens the wake-up on Cloud Run. If training fails, the image simply runs without it.
FROM eclipse-temurin:21-jre-alpine AS cds
WORKDIR /cds
COPY --from=build /app/target/*.jar app.jar
RUN java -Djarmode=tools -jar app.jar extract --destination app && rm app.jar
WORKDIR /cds/app
RUN java -XX:ArchiveClassesAtExit=app.jsa -XX:+UseSerialGC -XX:TieredStopAtLevel=1 \
      -Dspring.context.exit=onRefresh -Dspring.profiles.active=cloudrun \
      -Dspring.flyway.enabled=false \
      -DDB_URL=jdbc:postgresql://localhost:1/none -DDB_USERNAME=x -DDB_PASSWORD=x \
      -DJOBS_AUDIENCE=x -DJOBS_SERVICE_ACCOUNT=x \
      -Dmoneyreserve.auth.jwt-secret=cds-training-only-not-a-real-secret-000000 \
      -Dmoneyreserve.auth.sms.provider=textlk \
      -Dmoneyreserve.auth.sms.text-lk.api-token=x -Dmoneyreserve.auth.sms.text-lk.sender-id=x \
      -jar app.jar || (echo "CDS training failed; running without it" && rm -f app.jsa)

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN apk add --no-cache curl
COPY --from=cds /cds/app/ ./

# Run as an unprivileged user rather than root.
RUN addgroup -g 1001 appuser && \
    adduser -D -u 1001 -G appuser appuser && \
    chown -R appuser:appuser /app
USER appuser

# The port comes from PORT (server.port reads it; Cloud Run sets it); 8087 is the local default.
EXPOSE 8087
# Small container that starts often (Cloud Run scales to zero): serial collector, C1-only compiler,
# and the CDS archive when present (-Xshare:auto falls back silently if it does not match).
ENTRYPOINT ["sh", "-c", "exec java -XX:MaxRAMPercentage=70.0 -XX:+UseSerialGC -XX:TieredStopAtLevel=1 -Xss512k -XX:SharedArchiveFile=app.jsa -Xshare:auto -jar app.jar"]
