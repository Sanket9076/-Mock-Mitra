# 🤖 Mock Mitra
### Elevating Technical Interviews with AI-Driven Intelligence
![Version](https://img.shields.io/badge/version-2.0.0-A855F7?style=for-the-badge)
![Deployment](https://img.shields.io/badge/deployment-docker-1E3A8A?style=for-the-badge&logo=docker)
![Backend](https://img.shields.io/badge/Spring_Boot-3.4-6DB33F?style=for-the-badge&logo=springboot)

![Mock Mitra Hero](docs/assets/screenshots/hero_landing.png)

**Mock Mitra** is a full-stack AI technical interview platform designed to bridge the gap between static coding practice and real-world technical interviews. Built with a **React + TypeScript** frontend and a **Java 21 / Spring Boot 3** backend powered by **Google Gemini (`gemini-2.5-flash`)** (with optional NVIDIA NIM support), Mock Mitra simulates adaptive interviews, stores session history in **MongoDB**, and generates structured macro performance reports.

---

## ✨ Key Features

- 🧠 **AI Technical Strategist**: Powered by Google Gemini (`gemini-2.5-flash`, with optional NVIDIA NIM fallback) for contextual questioning and macro evaluation.
- 🎯 **Domain-Specific Tracks**: Tailored tracks for MERN Stack, Backend Engineering, Java Enterprise, and Data Analysis, backed by a curated question bank plus dynamic AI follow-ups.
- 📊 **Macro Performance Reports**: Final evaluations scored 0–100 across communication, technical depth, confidence, and overall readiness, with persistent history in the Dashboard.
- 💬 **Intelligent Chat Assistant**: Persistent AI companion (`/bot/chat`) to guide candidates and answer technical questions.
- 🎨 **Interactive UI**: Built with React, Tailwind CSS, Framer Motion, Spline, and UnicornStudio.
- 🔐 **Spring Security & JWT**: Stateless JWT authentication and BCrypt password hashing protecting interview endpoints.
- 🐳 **Docker Compose Deployment**: Containerized MongoDB, Spring Boot API, and Nginx-served React frontend.

---

## 📺 Demo Walkthrough

![Mock Mitra Walkthrough](docs/assets/recordings/demo_walkthrough.webp)

---

## 🏗️ Architecture & Workflow

```mermaid
graph TD
    User((User)) -->|HTTP| Frontend[React SPA + Nginx Proxy]
    Frontend -->|/users, /api, /bot| Backend[Spring Boot 3 REST API]
    Backend -->|AI Inference| AI[Google Gemini / NVIDIA NIM]
    Backend -->|Persistence| DB[(MongoDB)]
```

### The Interview Flow
1. **Authentication**: Users register/login via Spring Security (`/users/register`, `/users/login`) and receive a signed JWT.
2. **Contextual Questioning**: `/api/interview/generate-question` serves track-specific questions without repetition and uses NVIDIA NIM once the track bank is exhausted.
3. **Speech-to-Text Capture**: Candidates answer via live microphone transcription and webcam preview.
4. **Macro Evaluation & History**: `/api/interview/submit-and-analyze` evaluates the full Q&A transcript, saves the report to MongoDB, and powers `/api/interview/history/{username}`.

---

## 💻 Tech Stack

### Frontend
| Tech | Purpose |
| :--- | :--- |
| **React 18 & TypeScript** | Core SPA components, routing, and state management |
| **Tailwind CSS** | Utility-first dark glassmorphism styling |
| **Framer Motion** | Animations and transitions |
| **Spline & UnicornStudio** | Interactive 3D scenes and backgrounds |
| **Nginx** | Production static hosting and reverse proxy to Spring Boot |

### Backend
| Tech | Purpose |
| :--- | :--- |
| **Java 21 / Spring Boot 3.4** | REST API runtime and application core |
| **Spring Security & JJWT** | Stateless JWT authentication and BCrypt password hashing |
| **Spring Data MongoDB** | Persistence for users, interview transcripts, reports, and questions |
| **Google Gemini (`gemini-2.5-flash`) / NVIDIA NIM** | AI question generation, chatbot responses, and macro scoring |

---

## 📂 Folder Structure

```text
├── frontend                        # React + TypeScript + Tailwind SPA
│   ├── src
│   │   ├── api                     # Axios client, auth interceptor & endpoint config
│   │   ├── Components              # Interview room, Chatbot, NavBar, 3D hero
│   │   ├── Pages                   # Home, Dashboard, Login, Signup, Contact
│   │   └── Routes                  # React Router configuration
│   ├── nginx.conf                  # Reverse proxy for /api, /users, /bot, /questions
│   └── Dockerfile                  # Multi-stage Node build + Nginx runtime
├── springboot-backend              # Java 21 / Spring Boot 3 backend
│   ├── src/main/java/com/mockmitra # Controllers, Services, Models, Security, Config
│   ├── src/main/resources          # application.properties & data/questions.json
│   ├── src/test/java/com/mockmitra # Unit & WebMvc security tests
│   └── Dockerfile                  # Multi-stage Maven build + Temurin 21 JRE runtime
├── docs                            # Screenshots and demo recording assets
├── docker-compose.yml              # MongoDB + Spring Boot + Frontend orchestration
└── .env.example                    # Environment variable template
```

---

## 🛠️ Installation & Setup

### Prerequisites
- **Docker & Docker Compose** (optional, for containerized local setup)
- **Java 21+** (for running the Spring Boot backend locally via `./mvnw`)
- **Node.js 18+** (only needed to run/build the React frontend locally via `npm`)
- **MongoDB** (local instance, Docker container, or MongoDB Atlas for cloud deployment)
- **Google Gemini API Key** (or NVIDIA NIM API Key)

### Environment Configuration
1. **Clone the repository:**
   ```bash
   git clone https://github.com/Sanket9076/-Mock-Mitra.git
   cd -Mock-Mitra
   ```

2. **Configure environment variables:**
   Copy `.env.example` to `.env` in the repository root and set your credentials:
   ```env
   GEMINI_API_KEY=your_gemini_api_key_here
   JWT_SECRET=your_long_random_jwt_secret
   MONGO_URI=mongodb://127.0.0.1:27017/mock_mitra
   PORT=8080
   ```

---

## ⚡ Running Locally

### Option 1: Using Docker Compose (Recommended)
```bash
docker compose up --build
```
- **Frontend (Nginx):** `http://localhost` (port `80`)
- **Spring Boot Backend:** `http://localhost:8080`
- **Health Check:** `http://localhost:8080/api/health`

### Option 2: Run Services Individually
**Start MongoDB** on `127.0.0.1:27017`, then:

**Start the Spring Boot Backend:**
```bash
cd springboot-backend
./mvnw spring-boot:run
```
*(On Windows PowerShell, use `.\mvnw.cmd spring-boot:run`)*

**Start the React Frontend:**
```bash
cd frontend
npm install --legacy-peer-deps
npm start
```
- Frontend dev server: `http://localhost:3000`
- Backend API: `http://localhost:8080`

### Option 3: Deploy to Render (Backend) + Vercel (Frontend)

#### 1. Database (MongoDB Atlas)
Create a free cluster on [MongoDB Atlas](https://www.mongodb.com/atlas), allow network access (`0.0.0.0/0` for Render), and copy the connection string (`mongodb+srv://...`).

#### 2. Backend on Render (Spring Boot Docker)
Use the included [render.yaml](render.yaml) Blueprint or create a **Web Service** on Render:
- **Root Directory:** `springboot-backend`
- **Runtime:** `Docker` (auto-detects `springboot-backend/Dockerfile`)
- **Health Check Path:** `/api/health`
- **Environment Variables:**
  - `MONGO_URI` = your MongoDB Atlas connection string
  - `GEMINI_API_KEY` = your Google Gemini API key
  - `AI_PROVIDER` = `gemini`
  - `GEMINI_MODEL` = `gemini-2.5-flash`
  - `JWT_SECRET` = a long random secret string

#### 3. Frontend on Vercel (React)
Import the repository on Vercel using [frontend/vercel.json](frontend/vercel.json):
- **Root Directory:** `frontend`
- **Environment Variables:**
  - `REACT_APP_API_URL` = your Render backend URL (e.g., `https://mock-mitra-backend.onrender.com`, no trailing slash)

---

## 🧪 Running Tests

**Backend (JUnit 5 + Spring Security MockMvc):**
```bash
cd springboot-backend
./mvnw test
```

**Frontend production build check:**
```bash
cd frontend
npm run build
```

---

## 🛡️ Authentication & Security
- **BCrypt Hashing**: Passwords are hashed using `BCryptPasswordEncoder` (strength 10).
- **Stateless JWT**: `/api/interview/**` and `/questions/add` require a valid `Authorization: Bearer <token>` header validated by `JwtAuthenticationFilter`.
- **Reverse Proxy**: In Docker production, Nginx proxies `/api`, `/users`, `/bot`, and `/questions` directly to the Spring Boot container.
