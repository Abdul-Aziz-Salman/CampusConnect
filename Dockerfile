# ---- build ----
FROM eclipse-temurin:17-jdk AS build
WORKDIR /app
COPY src/main ./src/main
RUN mkdir out && javac -d out -sourcepath src/main/java src/main/java/com/campusconnect/Main.java

# ---- run ----
FROM eclipse-temurin:17-jre
WORKDIR /app
RUN useradd --system --uid 10001 app && mkdir -p /app/data && chown app /app/data
COPY --from=build /app/out ./out
COPY web ./web
# PORT being set is what switches the server to online mode. Hosting platforms override this value.
ENV PORT=8080
ENV DATA_FILE=/app/data/campusconnect.json
USER app
EXPOSE 8080
CMD ["java", "-Xmx256m", "-cp", "out", "com.campusconnect.Main"]
