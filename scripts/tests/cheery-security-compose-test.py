#!/usr/bin/env python3
"""Check effective CHEERY overlay values without starting containers."""
import json
import subprocess
from pathlib import Path

root = Path(__file__).resolve().parents[2]
base = ['docker', 'compose', '--env-file', '.env.release.example', '-f', 'compose.release.yml']

def render(extra):
    result = subprocess.run(base + extra + ['config', '--format', 'json'], cwd=root,
                            capture_output=True, text=True, check=True)
    return json.loads(result.stdout)

original = render([])
effective = render(['-f', 'compose.cheery-security.yml'])
expected = {
    'server': {
        'SKILLHUB_BUILTIN_SKILLS_ENABLED': 'false',
        'SKILLHUB_SECURITY_SCANNER_ENABLED': 'true',
        'SKILLHUB_SCANNER_USE_BEHAVIORAL': 'true',
        'SKILLHUB_SCANNER_USE_LLM': 'false',
        'SKILLHUB_SCANNER_USE_AI_DEFENSE': 'false',
        'SKILLHUB_SCANNER_USE_VIRUSTOTAL': 'false',
        'SKILLHUB_SCANNER_USE_TRIGGER': 'false',
        'SKILLHUB_BUSINESS_LOGS_ENABLED': 'false',
        'SKILLHUB_BUSINESS_LOGS_ENDPOINT': '',
        'SKILLHUB_TRACING_MODE': 'none',
        'MANAGEMENT_OTLP_TRACING_ENDPOINT': '',
        'SKILLHUB_NOTIFICATION_EMAIL_ENABLED': 'false',
        'SKILLHUB_AUTH_MOCK_ENABLED': 'false',
        'SKILLHUB_AI_ENABLED': 'false',
        'SKILLHUB_AI_BASE_URL': '',
        'SKILLHUB_AI_API_KEY': '',
        'SKILLHUB_DISCOVERY_ENABLED': 'false',
        'SKILLHUB_ENTERPRISE_OIDC_ENABLED': 'false',
        'SKILLHUB_ENTERPRISE_OIDC_LOGIN_ENABLED': 'false',
        'SKILLHUB_ENTERPRISE_DINGTALK_LOGIN_ENABLED': 'false',
        'SKILLHUB_ENTERPRISE_WECOM_LOGIN_ENABLED': 'false',
        'SKILLHUB_AUTH_ENTERPRISE_LDAP_ENABLED': 'false',
        'SKILLHUB_AUTH_ENTERPRISE_CAS_ENABLED': 'false',
        'SKILLHUB_AUTH_ENTERPRISE_SAML_ENABLED': 'false',
        'SKILLHUB_AUTH_ENTERPRISE_GATEWAY_ENABLED': 'false',
        'SKILLHUB_IDENTITY_FEISHU_DIRECTORY_ENABLED': 'false',
        'SKILLHUB_IDENTITY_LDAP_SYNC_ENABLED': 'false',
        'SKILLHUB_IDENTITY_DIRECTORY_PULL_SCHEDULING_ENABLED': 'false',
        'SKILLHUB_IDENTITY_DIRECTORY_ENABLED': 'false',
        'SKILLHUB_IDENTITY_DIRECTORY_GROUPS_ENABLED': 'false',
        'SKILLHUB_ENTERPRISE_OIDC_SELF_LINK_ENABLED': 'false',
        'SKILLHUB_DISCOVERY_MODE': '',
        'SKILLHUB_SCANNER_USE_META': 'false',
        'SKILLHUB_OWNERSHIP_CONVERSION_ENABLED': 'false',
    },
    'skill-scanner': {
        'SKILL_SCANNER_LLM_API_KEY': '',
        'SKILL_SCANNER_LLM_BASE_URL': '',
        'SKILL_SCANNER_LLM_MODEL': '',
    },
    'web': {
        'SKILLHUB_WEB_ANALYTICS_CONFIG': '',
        'SKILLHUB_WEB_ANALYTICS_UPSTREAM': '',
        'SKILLHUB_WEB_AUTH_ENTERPRISE_OIDC_ENABLED': 'false',
        'SKILLHUB_WEB_AUTH_ENTERPRISE_LDAP_ENABLED': 'false',
        'SKILLHUB_WEB_AUTH_ENTERPRISE_CAS_ENABLED': 'false',
        'SKILLHUB_WEB_AUTH_ENTERPRISE_SAML_ENABLED': 'false',
        'SKILLHUB_WEB_AUTH_ENTERPRISE_GATEWAY_ENABLED': 'false',
        'SKILLHUB_ENTERPRISE_DINGTALK_LOGIN_ENABLED': 'false',
        'SKILLHUB_ENTERPRISE_WECOM_LOGIN_ENABLED': 'false',
    },
}
for service, flags in expected.items():
    for name, value in flags.items():
        assert effective['services'][service]['environment'].get(name) == value, (service, name)
    for field in ('image', 'ports', 'volumes', 'networks'):
        assert original['services'][service].get(field) == effective['services'][service].get(field), (service, field)
print('PASS: effective security flags; image, ports, volumes and networks preserved')
