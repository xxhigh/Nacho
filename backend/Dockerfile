FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -B dependency:go-offline
COPY src ./src
RUN mvn -B package -DskipTests

FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S practice && adduser -S practice -G practice && mkdir -p /data/media && chown practice:practice /data/media
WORKDIR /app
COPY --from=build /app/target/practice-api-0.1.0-SNAPSHOT.jar app.jar
USER practice
EXPOSE 8081
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-jar", "app.jar"]
