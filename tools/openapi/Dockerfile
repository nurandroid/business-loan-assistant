FROM python:3.12.8-slim
WORKDIR /validator
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt
COPY validate.py .
WORKDIR /workspace
ENTRYPOINT ["python", "/validator/validate.py"]
