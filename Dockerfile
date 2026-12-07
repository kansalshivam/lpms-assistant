FROM maven:3.9-eclipse-temurin-25 AS build
WORKDIR /src
COPY backend/pom.xml backend/
RUN mvn -q -B -f backend/pom.xml dependency:go-offline
COPY frontend frontend
COPY backend/src backend/src
RUN mvn -q -B -f backend/pom.xml package

FROM eclipse-temurin:25-jre
RUN apt-get update && apt-get -y upgrade && rm -rf /var/lib/apt/lists/* /usr/bin/pebble
WORKDIR /app
COPY --from=build /src/backend/target/lpms-assistant.jar app.jar
COPY knowledge knowledge
ENV KNOWLEDGE_FOLDER=/app/knowledge
USER 10001
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
