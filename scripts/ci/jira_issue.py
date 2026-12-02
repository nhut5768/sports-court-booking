#!/usr/bin/env python3
"""Open (or update) a Jira Bug when the CI/CD pipeline fails.

Configuration comes from environment variables (GitHub secrets in CI):
  JIRA_BASE_URL     e.g. https://your-team.atlassian.net
  JIRA_EMAIL        Atlassian account email that owns the API token
  JIRA_API_TOKEN    API token from https://id.atlassian.com/manage-profile/security/api-tokens
  JIRA_PROJECT_KEY  e.g. SN
  JIRA_ISSUE_TYPE   optional, default "Bug"
Pipeline context: FAILED_STAGE, COMMIT_SHA, COMMIT_MESSAGE, COMMIT_AUTHOR, BRANCH, RUN_URL, DEPLOY_LOG (path, optional),
SONAR_URL (optional, SonarCloud dashboard linked from a failed security check).

One issue per commit: a second failure of the same commit adds a comment instead of a duplicate issue.
Without Jira configuration the script prints a warning and exits 0, so it never hides the real failure.
"""
import base64
import io
import json
import os
import sys
import urllib.error
import urllib.parse
import urllib.request

STAGES = {
    'test': 'Kiểm thử tự động (mvnw verify) thất bại',
    'security': 'Kiểm tra bảo mật và chất lượng mã (SonarCloud) không đạt',
    'build': 'Build Docker image thất bại',
    'deploy': 'Triển khai lên sannha.site thất bại',
    'smoke': 'Kiểm tra sau triển khai trên sannha.site thất bại',
}


def env(name, default=''):
    return os.environ.get(name, default).strip()


def adf_text(text):
    return {'type': 'text', 'text': text}


def adf_link(text, url):
    return {'type': 'text', 'text': text, 'marks': [{'type': 'link', 'attrs': {'href': url}}]}


def build_description(ctx, log_tail):
    rows = [
        ('Giai đoạn lỗi', STAGES.get(ctx['stage'], ctx['stage'])),
        ('Nhánh', ctx['branch']),
        ('Commit', ctx['sha']),
        ('Người commit', ctx['author']),
        ('Nội dung commit', ctx['message']),
    ]
    content = [{'type': 'paragraph', 'content': [adf_text('Pipeline CI/CD của Sân Nhà gặp lỗi và đã tự tạo phiếu này.')]}]
    content.append({'type': 'bulletList', 'content': [
        {'type': 'listItem', 'content': [{'type': 'paragraph', 'content': [adf_text(f'{k}: '), adf_text(v or '—')]}]}
        for k, v in rows]})
    if ctx['run_url']:
        content.append({'type': 'paragraph', 'content': [adf_text('Nhật ký đầy đủ: '), adf_link(ctx['run_url'], ctx['run_url'])]})
    if ctx['stage'] == 'security' and ctx['sonar_url']:
        content.append({'type': 'paragraph', 'content': [
            adf_text('Lỗ hổng, điểm nóng bảo mật và lỗi mã trên SonarCloud: '), adf_link(ctx['sonar_url'], ctx['sonar_url'])]})
    if ctx['stage'] in ('deploy', 'smoke'):
        content.append({'type': 'paragraph', 'content': [adf_text(
            'Khi triển khai lỗi, script trên VPS tự quay về image trước đó (không khôi phục database). '
            'Xem dòng ROLLBACK_COMPLETED hoặc ROLLBACK_FAILED trong nhật ký bên dưới.')]})
    if log_tail:
        content.append({'type': 'codeBlock', 'attrs': {'language': 'text'}, 'content': [adf_text(log_tail)]})
    return {'type': 'doc', 'version': 1, 'content': content}


def read_tail(path, lines=40):
    if not path or not os.path.isfile(path):
        return ''
    with open(path, encoding='utf-8', errors='replace') as f:
        return ''.join(f.readlines()[-lines:]).strip()[-6000:]


class Jira:
    def __init__(self, base, email, token):
        self.base = base.rstrip('/')
        self.auth = 'Basic ' + base64.b64encode(f'{email}:{token}'.encode()).decode()

    def call(self, method, path, body=None):
        data = json.dumps(body).encode() if body is not None else None
        req = urllib.request.Request(self.base + path, data=data, method=method, headers={
            'Authorization': self.auth, 'Accept': 'application/json', 'Content-Type': 'application/json'})
        with urllib.request.urlopen(req, timeout=30) as r:
            raw = r.read().decode()
            return json.loads(raw) if raw else {}


def main():
    ctx = {
        'stage': env('FAILED_STAGE', 'unknown'),
        'sha': env('COMMIT_SHA'),
        'message': env('COMMIT_MESSAGE').splitlines()[0][:200] if env('COMMIT_MESSAGE') else '',
        'author': env('COMMIT_AUTHOR'),
        'branch': env('BRANCH'),
        'run_url': env('RUN_URL'),
        'sonar_url': env('SONAR_URL'),
    }
    base, email, token, project = env('JIRA_BASE_URL'), env('JIRA_EMAIL'), env('JIRA_API_TOKEN'), env('JIRA_PROJECT_KEY')
    if not (base and email and token and project):
        print('::warning::Jira chưa được cấu hình (JIRA_BASE_URL/JIRA_EMAIL/JIRA_API_TOKEN/JIRA_PROJECT_KEY); bỏ qua tạo BUG.')
        return 0
    short = ctx['sha'][:7] or 'unknown'
    label = f'cicd-{short}'
    summary = ('[DEMO] ' if env('DEMO') == 'true' else '') + f'[CI/CD] {STAGES.get(ctx["stage"], ctx["stage"])} – commit {short}'
    description = build_description(ctx, read_tail(env('DEPLOY_LOG')))
    jira = Jira(base, email, token)
    try:
        jql = f'project = "{project}" AND labels = "{label}" AND statusCategory != Done ORDER BY created DESC'
        found = jira.call('GET', '/rest/api/3/search/jql?' + urllib.parse.urlencode({'jql': jql, 'fields': 'key', 'maxResults': 1}))
        issues = found.get('issues') or []
        if issues:
            key = issues[0]['key']
            jira.call('POST', f'/rest/api/3/issue/{key}/comment', {'body': description})
            print(f'Đã thêm bình luận vào {key}: {base.rstrip("/")}/browse/{key}')
            return 0
        fields = {
            'project': {'key': project},
            'issuetype': {'name': env('JIRA_ISSUE_TYPE') or 'Bug'},
            'summary': summary,
            'labels': ['cicd', 'auto-reported', 'bug', label],
            'description': description,
        }
        try:
            created = jira.call('POST', '/rest/api/3/issue', {'fields': fields})
        except urllib.error.HTTPError as e:
            detail = e.read().decode(errors='replace')
            # Kanban projects created from the default template may have no "Bug" type: fall back to Task.
            if e.code != 400 or 'issuetype' not in detail or env('JIRA_ISSUE_TYPE'):
                raise urllib.error.HTTPError(e.url, e.code, e.reason, e.headers, io.BytesIO(detail.encode()))
            print('::warning::Dự án Jira không có loại issue "Bug"; tạo "Task" có nhãn bug.')
            fields['issuetype'] = {'name': 'Task'}
            fields['summary'] = '[BUG] ' + summary
            created = jira.call('POST', '/rest/api/3/issue', {'fields': fields})
        key = created['key']
        print(f'Đã tạo BUG {key}: {base.rstrip("/")}/browse/{key}')
        summary_file = env('GITHUB_STEP_SUMMARY')
        if summary_file:
            with open(summary_file, 'a', encoding='utf-8') as f:
                f.write(f'Jira: [{key}]({base.rstrip("/")}/browse/{key})\n')
        return 0
    except urllib.error.HTTPError as e:
        detail = e.read().decode(errors='replace')[:500]
        print(f'::error::Jira trả về HTTP {e.code}: {detail}')
        return 1
    except (urllib.error.URLError, TimeoutError) as e:
        print(f'::error::Không kết nối được Jira: {e}')
        return 1


if __name__ == '__main__':
    sys.exit(main())
