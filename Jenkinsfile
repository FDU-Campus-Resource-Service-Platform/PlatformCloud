pipeline {
    agent any
    options {
        skipDefaultCheckout(true)
        disableConcurrentBuilds()
        timestamps()
        buildDiscarder(logRotator(numToKeepStr: '20'))
        timeout(time: 40, unit: 'MINUTES')
    }
    parameters {
        string(name: 'GIT_REF', defaultValue: 'main', description: '需要构建的后端分支、Tag 或提交；不改变流水线定义')
        choice(name: 'DEPLOY_ENVIRONMENT', choices: ['none', 'dev', 'test', 'prod'], description: 'none 只构建；dev/test 构建后部署；prod 晋级 TEST 当前整套版本')
        booleanParam(name: 'PUBLISH_IMAGES', defaultValue: true, description: '推送镜像并归档 release.json；部署 DEV/TEST 时必须勾选')
        booleanParam(name: 'DEPLOY_IDENTITY_SERVICE', defaultValue: true, description: '构建并按需部署 D 身份权限服务')
        booleanParam(name: 'DEPLOY_RESOURCE_SERVICE', defaultValue: true, description: '构建并按需部署 D 空间资源服务')
        booleanParam(name: 'DEPLOY_SUPPORT_SERVICE', defaultValue: true, description: '构建并按需部署 D 通知审计服务；PROD 忽略三项服务勾选')
        string(name: 'DEPLOY_CONFIG_REF', defaultValue: env.PLATFORM_DEPLOY_CONFIG_REF ?: 'main', description: 'Platform-Deploy 配置版本，使用管理员设置的默认版本即可')
    }
    environment {
        MAVEN_ARGS = '--settings /var/jenkins_home/.m2/settings.xml -Dmaven.repo.local=/var/jenkins_home/.m2/repository'
    }
    stages {
        stage('Validate selection') {
            steps {
                script {
                    if (params.DEPLOY_ENVIRONMENT in ['dev', 'test'] && !params.PUBLISH_IMAGES) {
                        error('部署 DEV/TEST 时请勾选 PUBLISH_IMAGES')
                    }
                    def services = []
                    if (params.DEPLOY_IDENTITY_SERVICE) { services << 'identity' }
                    if (params.DEPLOY_RESOURCE_SERVICE) { services << 'resource' }
                    if (params.DEPLOY_SUPPORT_SERVICE) { services << 'support' }
                    if (params.DEPLOY_ENVIRONMENT != 'prod' && services.isEmpty()) {
                        error('请至少勾选一个需要构建的服务')
                    }
                    env.SELECTED_SERVICES = services.join(' ')
                    echo(params.DEPLOY_ENVIRONMENT == 'prod'
                        ? 'PROD 晋级 TEST 当前整套镜像，不构建，不使用服务勾选'
                        : "本次构建服务：${env.SELECTED_SERVICES}")
                }
            }
        }
        stage('Checkout application') {
            when { expression { params.DEPLOY_ENVIRONMENT != 'prod' } }
            steps {
                script {
                    // 流水线工具来自任务固定的 SCM 版本，应用分支可独立选择。
                    deleteDir()
                    checkout scm
                    writeFile file: '.ci-pipeline/release-manifest.py', text: readFile('scripts/release-manifest.py')
                    stash name: 'pipeline-tools', includes: '.ci-pipeline/release-manifest.py', useDefaultExcludes: false
                    checkout([$class: 'GitSCM', branches: [[name: params.GIT_REF]],
                        userRemoteConfigs: scm.userRemoteConfigs,
                        extensions: [[$class: 'CleanBeforeCheckout']]])
                    unstash 'pipeline-tools'
                    env.IMAGE_TAG = 'git-' + sh(script: 'git rev-parse HEAD', returnStdout: true).trim()
                }
            }
        }
        stage('Compile and test') {
            when { expression { params.DEPLOY_ENVIRONMENT != 'prod' } }
            steps { sh 'bash ./mvnw --batch-mode --no-transfer-progress clean verify' }
        }
        stage('Build selected service images') {
            when { expression { params.DEPLOY_ENVIRONMENT != 'prod' } }
            steps {
                sh '''
                    set -eu
                    for service in $SELECTED_SERVICES; do
                        docker build --build-arg JAVA_IMAGE="$JAVA_IMAGE" \
                          --build-arg MODULE_NAME="platform-$service-service/platform-$service-biz" \
                          --build-arg VCS_REF="${IMAGE_TAG#git-}" \
                          -t "$PLATFORM_REGISTRY/platform-$service-service:$IMAGE_TAG" .
                    done
                '''
            }
        }
        stage('Publish selected images and manifest') {
            when { expression { params.PUBLISH_IMAGES && params.DEPLOY_ENVIRONMENT != 'prod' } }
            steps {
                withCredentials([usernamePassword(credentialsId: 'platform-registry', usernameVariable: 'REGISTRY_USER', passwordVariable: 'REGISTRY_PASSWORD')]) {
                    sh '''#!/bin/bash
                        set -eu
                        export DOCKER_CONFIG="$WORKSPACE/.docker-auth"
                        mkdir -p "$DOCKER_CONFIG"
                        trap 'rm -rf "$DOCKER_CONFIG"' EXIT
                        printf '%s' "$REGISTRY_PASSWORD" | docker login "$PLATFORM_REGISTRY" -u "$REGISTRY_USER" --password-stdin
                        for service in $SELECTED_SERVICES; do
                            docker push "$PLATFORM_REGISTRY/platform-$service-service:$IMAGE_TAG"
                        done
                        python3 .ci-pipeline/release-manifest.py --registry "$PLATFORM_REGISTRY" --tag "$IMAGE_TAG" --services $SELECTED_SERVICES --output release.json
                    '''
                }
                archiveArtifacts artifacts: 'release.json', fingerprint: true
            }
        }
        stage('Deploy selected environment') {
            when { expression { params.DEPLOY_ENVIRONMENT != 'none' } }
            steps {
                build job: 'Platform-Deploy', wait: true, parameters: [
                    string(name: 'ENVIRONMENT', value: params.DEPLOY_ENVIRONMENT),
                    string(name: 'RELEASE_URL', value: params.DEPLOY_ENVIRONMENT == 'prod' ? '' : "${env.BUILD_URL}artifact/release.json"),
                    string(name: 'GIT_REF', value: params.DEPLOY_CONFIG_REF)
                ]
            }
        }
    }
    post {
        always {
            script {
                if (params.DEPLOY_ENVIRONMENT != 'prod') {
                    junit allowEmptyResults: true, testResults: '**/target/surefire-reports/TEST-*.xml'
                }
            }
        }
    }
}
