"""生成独立的 Jenkins 沙箱任务配置，避免检出流水线本身时依赖 Git 长连接。"""
from pathlib import Path
from xml.etree import ElementTree as ET

pipeline = Path(__file__).with_name('Jenkinsfile').read_text(encoding='utf-8')
root = ET.Element('flow-definition', plugin='workflow-job')
ET.SubElement(root, 'description').text = 'M2 DEV · 验证 PlatformCloud、PlatformView 两端提交并发布教室服务和前端'
definition = ET.SubElement(root, 'definition', {
    'class': 'org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition',
    'plugin': 'workflow-cps',
})
ET.SubElement(definition, 'script').text = pipeline
ET.SubElement(definition, 'sandbox').text = 'true'
ET.SubElement(root, 'disabled').text = 'false'
print(ET.tostring(root, encoding='unicode'))
