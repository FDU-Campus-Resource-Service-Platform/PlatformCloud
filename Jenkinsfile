pipeline {
    agent any
    options {
        disableConcurrentBuilds()
        timestamps()
        buildDiscarder(logRotator(numToKeepStr: '20'))
        timeout(time: 40, unit: 'MINUTES')
    }
    parameters {
        string(name: 'GIT_REF', defaultValue: 'main', description: '构建分支或 Git 提交')
        booleanParam(name: 'PUBLISH_IMAGES', defaultValue: true, description: '测试通过后推送镜像')
        booleanParam(name: 'DEPLOY_DEV', defaultValue: false, description: '发布镜像后更新 DEV；TEST/PROD 在部署任务中晋级')
    }
    environment {
        MAVEN_ARGS = '--settings /var/jenkins_home/.m2/settings.xml -Dmaven.repo.local=/var/jenkins_home/.m2/repository'
    }
    stages {
        stage('Compile and test') {
            steps {
                sh 'bash ./mvnw --batch-mode --no-transfer-progress clean verify'
                script { env.IMAGE_TAG = 'git-' + sh(script: 'git rev-parse HEAD', returnStdout: true).trim() }
            }
        }
        stage('Build service images') {
            when { expression { params.PUBLISH_IMAGES } }
            steps {
                sh '''
                    set -eu
                    for service in identity resource support maintenance; do
                        docker build --build-arg JAVA_IMAGE="$JAVA_IMAGE" \
                          --build-arg MODULE_NAME="platform-$service-service/platform-$service-biz" \
                          --build-arg VCS_REF="${IMAGE_TAG#git-}" \
                          -t "$PLATFORM_REGISTRY/platform-$service-service:$IMAGE_TAG" .
                    done
                '''
            }
        }
        stage('Publish images and manifest') {
            when { expression { params.PUBLISH_IMAGES } }
            steps {
                withCredentials([usernamePassword(credentialsId: 'platform-registry', usernameVariable: 'REGISTRY_USER', passwordVariable: 'REGISTRY_PASSWORD')]) {
                    sh '''#!/bin/bash
                        set -eu
                        export DOCKER_CONFIG="$WORKSPACE/.docker-auth"
                        mkdir -p "$DOCKER_CONFIG"
                        trap 'rm -rf "$DOCKER_CONFIG"' EXIT
                        printf '%s' "$REGISTRY_PASSWORD" | docker login "$PLATFORM_REGISTRY" -u "$REGISTRY_USER" --password-stdin
                        for service in identity resource support maintenance; do
                            docker push "$PLATFORM_REGISTRY/platform-$service-service:$IMAGE_TAG"
                        done
                        python3 scripts/release-manifest.py --registry "$PLATFORM_REGISTRY" --tag "$IMAGE_TAG" --output release.json
                    '''
                }
                archiveArtifacts artifacts: 'release.json', fingerprint: true
            }
        }
        stage('Deploy DEV') {
            when { expression { params.PUBLISH_IMAGES && params.DEPLOY_DEV } }
            steps {
                build job: 'Platform-Deploy', wait: true, parameters: [
                    string(name: 'ENVIRONMENT', value: 'dev'),
                    string(name: 'RELEASE_URL', value: "${env.BUILD_URL}artifact/release.json"),
                    string(name: 'GIT_REF', value: 'main')
                ]
            }
        }
    }
    post {
        always { junit allowEmptyResults: true, testResults: '**/target/surefire-reports/TEST-*.xml' }
    }
}
