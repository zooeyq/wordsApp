import os, sys, smtplib, ssl
from email.message import EmailMessage
env=os.environ
msg=EmailMessage()
msg["To"]=sys.stdin.readline().strip()
msg["From"]=env["WORDS_SMTP_FROM"]
msg["Subject"]="wordsApp 账号验证"
msg.set_content(sys.stdin.read())
with smtplib.SMTP_SSL(env["WORDS_SMTP_HOST"],int(env.get("WORDS_SMTP_PORT","465")),timeout=15,context=ssl.create_default_context()) as client:
    client.login(env["WORDS_SMTP_USER"],env["WORDS_SMTP_PASSWORD"])
    client.send_message(msg)