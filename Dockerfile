FROM eclipse-temurin:17-jdk-noble AS build
WORKDIR /workspace
COPY build.gradle settings.gradle gradlew ./
COPY gradle/wrapper/ gradle/wrapper/
COPY src/main/ src/main/
RUN sh ./gradlew --no-daemon bootJar

FROM eclipse-temurin:17-jre-noble
WORKDIR /app
COPY --from=build /workspace/build/libs/notification-service-*.jar app.jar
USER 10001:10001
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
