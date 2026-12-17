FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY . .
RUN mvn -B -ntp -DskipTests package
FROM eclipse-temurin:21-jre
RUN groupadd --gid 10001 riddler && useradd --uid 10001 --gid 10001 --no-create-home --shell /usr/sbin/nologin riddler \
    && install -d -o 10001 -g 10001 -m 0750 /data
WORKDIR /app
COPY --from=build /src/riddler-server/target/riddler-server-3.0.0-SNAPSHOT.jar /app/app.jar
ENV STORAGE_PATH=/data
USER 10001:10001
EXPOSE 7070
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
