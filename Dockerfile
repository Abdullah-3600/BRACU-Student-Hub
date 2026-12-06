# Builds and runs the Ktor backend (the :server module). Used by Render.
FROM gradle:8.9-jdk17 AS build
WORKDIR /home/gradle/project
COPY . .
RUN rm -f gradle/gradle-daemon-jvm.properties
ENV SERVER_ONLY=true
RUN gradle :server:installDist --no-daemon -x test

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /home/gradle/project/server/build/install/server /app
ENV PORT=8080
EXPOSE 8080
CMD ["/app/bin/server"]
