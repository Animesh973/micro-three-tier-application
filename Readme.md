[![Live Demo](https://img.shields.io/badge/Live%20Demo-Visit-00C7B7?style=for-the-badge&logo=vercel)](https://68.183.83.161.nip.io/)
# 📄 Veridox

An AI-powered web application designed to help users upload, scan, and analyze legal contracts (PDFs) for potential risks, compliance issues, and key terms. Built with a decoupled **React (Vite)** frontend and a **Spring Boot** backend, utilizing **Tesseract OCR** and Large Language Models for deep analysis.

# Live Link: https://68.183.83.161.nip.io/
---
## 📸 Screenshots
![App Screenshot]<img width="1362" height="603" alt="Screenshot 2026-05-23 182255" src="https://github.com/user-attachments/assets/97ea1b94-fcaf-482d-b38e-a70158683c60" />
<img width="422" height="512" alt="Screenshot 2026-05-23 182304" src="https://github.com/user-attachments/assets/ab3d78af-ddea-46b0-a9c4-6ec813b711bb" />
<img width="1362" height="593" alt="Screenshot 2026-05-23 182444" src="https://github.com/user-attachments/assets/f3424ea0-f43b-4784-bd93-ec062a15d459" />

## ✨ Key Features

* **Secure Authentication:** HttpOnly Cookie-based JWT authentication. Includes SNS-confirmed email subscriptions, per-login OTP verification, Password Reset, and **Google OAuth2** login.
* **AI-Powered Analysis:** Upload PDF contracts to automatically extract text via Tesseract OCR and analyze risk levels, jurisdiction compliance, and contract clauses using AI.
* **Smart Dashboard:** View all uploaded contracts, risk badges (Low/Medium/High), processing status, and historical data.
* **Admin Console:** Dedicated admin capabilities to monitor system uploads, view file sizes and page counts, and manage user data.
* **Rate Limiting & Quotas:** Built-in daily upload quotas for standard users with live countdown timers.
* **Interactive Chat:** Chat directly with the AI regarding specific contracts to ask legal questions and get summaries.

---

## 🛠️ Tech Stack

**Frontend (Client)**
* React.js (Vite)
* React-Bootstrap & Tailwind (Glassmorphism UI)
* Axios (with secure credential interceptors)
* React-Router-DOM
* PDF-lib

**Backend (Server)**
* Java 17
* Spring Boot 3.x (Web, Data MongoDB, Security, Mail, OAuth2)
* Spring Security (Stateless JWT via HttpOnly Cookies)
* Tesseract OCR (Optical Character Recognition)
* Generative AI Integration (Gemini/Groq)

**Database & Infrastructure**
* MongoDB / MongoDB Atlas

---

## 🚀 Getting Started

### Prerequisites
Make sure you have the following installed on your machine:
* **Java 17**
* **Node.js (v20+)**
* **Maven**
* **Docker Compose** (for the three-container setup)

### Run with Docker Compose
Copy `.env.example` to `.env`, then set the credentials and API keys you want to use. In PowerShell:

```powershell
Copy-Item .env.example .env
```

From the project root, start the frontend, backend, and MongoDB containers:

```bash
docker compose up --build
```

Open `http://localhost:8081`. The services share a Compose bridge network: the frontend proxies API and Google OAuth requests to `backend:8081`, and the backend connects to `mongodb:27017`. Set `MONGODB_URI` in `.env` to use MongoDB Atlas instead of the local MongoDB container.

MongoDB data persists in the `mongodb_data` volume, and uploaded PDFs persist in `pdf_data`, mounted at `PDF_STORAGE_PATH`. `docker compose down` keeps both volumes; `docker compose down -v` deletes them.

To run and verify three backend replicas locally:

```bash
docker compose up --build --scale backend=3 -d
docker compose ps backend
docker compose exec frontend nslookup backend
docker compose exec frontend wget -qO- http://backend:8081/actuator/health
```

The Nginx frontend resolves the `backend` service through Docker DNS, so it can discover scaled or recreated backend containers. MongoDB remains a single container. User registrations and OTP state are stored in MongoDB; token blacklist entries and rate-limit buckets remain in memory and are not shared across backend replicas.

The ECS deployment uses `Dockerfile.ecs`, which packages the frontend into the Spring Boot image for the existing single-service ALB setup. Local Compose still runs frontend, backend, and MongoDB as separate containers.

On ECS, secrets are read from SSM Parameter Store and uploaded PDFs are stored on EFS.

The Terraform platform deployment uses separate frontend and backend EC2 Auto Scaling Groups. The public ALB routes to frontend instances; frontend Nginx proxies API and OAuth requests through a private ALB to backend instances. Each ASG has its own target-group health check and CPU-based scaling policy. Backend instances mount an environment-specific EFS access point for uploaded PDFs and read MongoDB Atlas credentials from that environment's SSM Parameter Store path.

The application GitHub Actions workflow is triggered by the platform workflow only after the selected infrastructure apply succeeds. It builds/pushes both service images, then refreshes the corresponding frontend and backend ASGs. Configure required reviewers on the `prod` GitHub Environment in both repositories to gate production infrastructure changes and application refreshes.

The platform creates one persistent, environment-specific SNS OTP topic and passes its ARN to backend instances. Standard signup and new Google OAuth registration create a per-user email subscription; the user must confirm SNS's subscription email before login OTPs can be delivered. The application adds a filter policy keyed by the MongoDB user ID, so a topic publish is routed only to that user's confirmed email subscription. Native SNS email uses AWS's sender identity; it cannot send from a custom verified From address. Local Docker runs need `AWS_REGION`, `SNS_OTP_TOPIC_ARN`, and AWS SDK credentials with access to that topic. Password-reset emails still use Brevo and require `BREVO_API_KEY`.

Use a separate Terraform workspace and matching variable file for each environment:

```bash
cd three-tier-platform
terraform init
terraform workspace new dev
terraform plan -var-file=environments/dev.tfvars
terraform workspace new prod
terraform plan -var-file=environments/prod.tfvars
```

Select the corresponding workspace before applying. Desired capacity applies independently to both ASGs, so a desired capacity of two means two frontend and two backend instances per environment. After a successful platform apply, the application workflow publishes `frontend-<image_tag>` and `backend-<image_tag>` to that environment's ECR repository and refreshes both groups. New instances retry image pulls while the application images are being published.

To stop the containers, run:

```bash
docker compose down
```

### Local email configuration
To use SNS OTP email delivery with Docker Compose, set the topic ARN and region in `.env`, and export AWS credentials in the shell before starting Compose. The backend container receives the AWS SDK credentials from the host environment. Do not commit credentials. In AWS, the backend EC2 role receives the required permissions automatically.

```properties
AWS_REGION=ap-southeast-2
SNS_OTP_TOPIC_ARN=arn:aws:sns:ap-southeast-2:<account-id>:veridox-dev-otp
```

### 2. Running Locally
**Start the Backend:**
Ensure you have Tesseract OCR installed on your local OS, then run:
```bash
./mvnw clean install
./mvnw spring-boot:run
```
The Spring Boot server will start on port 8080.

**Start the Frontend:**
Open a new terminal window:
```bash
cd client
npm install
npm run dev
```
The React development server will start on port 5173.

🔒 Security Architecture
This application implements enterprise-grade security for handling sensitive legal documents:

Stateless Sessions: Server memory is protected by using JSON Web Tokens (JWT).

XSS Protection: Tokens are never stored in localStorage. They are managed entirely by the browser via HttpOnly, Secure Cookies.

CSRF Protection: Configured via Spring Security with explicit CORS origin mappings.

Auto-Logout: Frontend implements an inactivity tracker that automatically destroys the session after 30 minutes of idle time.