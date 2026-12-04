FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY backend/pom.xml .
COPY backend/src src
RUN mvn -B package -DskipTests
FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /src/target/relatorios-0.1.0.jar app.jar
USER 10001
ENTRYPOINT ["java","-jar","app.jar"]
