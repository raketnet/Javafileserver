FROM eclipse-temurin:21-jre
WORKDIR /app
COPY target/riddler-parser-runtime-3.0.0-SNAPSHOT-standalone.jar /app/parser.jar
USER 10001:10001
ENTRYPOINT ["java","-XX:+UseSerialGC","-XX:ActiveProcessorCount=1","-Xmx128m","-Djava.io.tmpdir=/tmp","-jar","/app/parser.jar"]
