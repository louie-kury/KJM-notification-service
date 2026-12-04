FROM eclipse-temurin:17-jre-noble AS builder
WORKDIR /builder
COPY build/libs/notification-service-*.jar app.jar
RUN java -Djarmode=tools -jar app.jar extract --layers --destination /extracted

FROM eclipse-temurin:17-jre-noble
WORKDIR /application
COPY --from=builder /extracted/dependencies/ ./
COPY --from=builder /extracted/spring-boot-loader/ ./
COPY --from=builder /extracted/snapshot-dependencies/ ./
COPY --from=builder /extracted/application/ ./

EXPOSE 8080
USER 10001:10001
ENTRYPOINT ["java", "-jar", "app.jar"]
