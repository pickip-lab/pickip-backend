FROM eclipse-temurin:21-jdk AS build

WORKDIR /workspace
COPY gradlew build.gradle settings.gradle ./
COPY gradle ./gradle
COPY src ./src
RUN chmod +x gradlew && ./gradlew --no-daemon bootJar

FROM eclipse-temurin:21-jre

RUN groupadd --system pickip && useradd --system --gid pickip --home-dir /app pickip
WORKDIR /app
COPY --from=build --chown=pickip:pickip /workspace/build/libs/*.jar /app/pickip.jar
USER pickip

ENV SPRING_PROFILES_ACTIVE=prod
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/pickip.jar"]
