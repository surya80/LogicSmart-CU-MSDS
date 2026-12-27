FROM eclipse-temurin:17-jdk AS build
WORKDIR /app
COPY src/ src/
RUN mkdir -p out && javac --release 17 -encoding UTF-8 -d out src/Main.java src/Xlsx.java src/Tests.java
FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /app/out/ out/
COPY data/ data/
ENV PORT=8080
EXPOSE 8080
ENTRYPOINT ["java","-cp","out","Main","serve","data"]
