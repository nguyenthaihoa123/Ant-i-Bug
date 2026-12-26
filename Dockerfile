FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /work
COPY . .
RUN mvn -B -ntp -f ant-reactor.xml -DskipTests package
FROM build AS smoke
ENTRYPOINT ["mvn","-B","-ntp","-f","ant-reactor.xml","-pl","ant-web","-am","test","-Dsurefire.failIfNoSpecifiedTests=false","-Dtest=AntExecution"]
CMD ["-Dant.suite=RunnerApiTest","-Dant.tags=smoke"]
