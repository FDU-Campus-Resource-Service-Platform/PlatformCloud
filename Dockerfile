ARG JAVA_IMAGE=eclipse-temurin:21-jre
FROM ${JAVA_IMAGE}
ARG MODULE_NAME
ARG VCS_REF=unknown
LABEL org.opencontainers.image.source="https://github.com/FDU-Campus-Resource-Service-Platform/PlatformCloud" \
      org.opencontainers.image.revision="${VCS_REF}"
WORKDIR /app
COPY ${MODULE_NAME}/target/*-biz-1.0.0.jar /app/app.jar
ENV TZ=Asia/Shanghai
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
