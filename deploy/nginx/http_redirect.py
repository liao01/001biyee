"""把 80 端口的网站和管理站改为跳转 HTTPS；接口仍保留 HTTP，供小程序匿名读取。可重复执行。"""
import re
import sys
from pathlib import Path

PATTERN = re.compile(r"location = /(travel|travel-admin) \{ return 301 /\1/; \}\nlocation /\1/ \{\n.*?\n\}\n", re.S)


def redirect(text: str, host: str = "42.193.184.77") -> str:
    start, end = text.index("# BEGIN LYW ROUTES"), text.index("# END LYW ROUTES")
    block, count = PATTERN.subn(
        lambda m: f"location = /{m[1]} {{ return 301 https://{host}/{m[1]}/; }}\n"
                  f"location /{m[1]}/ {{ return 301 https://{host}$request_uri; }}\n", text[start:end])
    if count == 0 and f"location /travel/ {{ return 301 https://{host}$request_uri; }}" in text:
        return text
    if count != 2:
        raise SystemExit(f"expected two site routes, found {count}")
    return text[:start] + block + text[end:]


if __name__ == "__main__":
    results = [(Path(name), redirect(Path(name).read_text(encoding="utf-8"))) for name in sys.argv[1:]]
    for path, text in results:
        path.write_text(text, encoding="utf-8")
