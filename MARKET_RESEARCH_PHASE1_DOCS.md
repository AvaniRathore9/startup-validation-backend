# FirstCheck – Market Research Engine (Phase 1 API Integration)

## 1. Integrated External APIs & Free-Tier Limits

| Provider | Endpoint | API Key Env Var | Free-Tier Limits & Notes |
| :--- | :--- | :--- | :--- |
| **Brave Search API** | `GET https://api.search.brave.com/res/v1/web/search` | `BRAVE_API_KEY` | Usage-based with \$5/month free credits (~1,000 requests/month); 50 req/sec burst; `X-Subscription-Token` header; `429` if exceeded. |
| **Tavily Search API** | `POST https://api.tavily.com/search` | `TAVILY_API_KEY` | Researcher free plan: 1,000 credits/month (1 credit basic, 2 advanced), 100 RPM; `Authorization: Bearer` header. Extractions are **not** verified financial facts. |
| **Hacker News API** | `https://hacker-news.firebaseio.com/v0/` | None | Public Firebase JSON API (`topstories`, `newstories`, `beststories`, `item/{id}`). No key required. |
| **Stack Exchange API v2.3** | `https://api.stackexchange.com/2.3/search/advanced` | Optional `STACK_EXCHANGE_KEY` | 300 req/day per IP without key (10,000/day with Stack Apps key). Always GZIP-compressed; enforces `backoff` field. |

---

## 2. Setting Environment Variables (Windows PowerShell)

```powershell
$env:BRAVE_API_KEY="your-brave-api-key"
$env:TAVILY_API_KEY="tvly-your-tavily-key"
```

Never hardcode keys in Java source files or `application.properties`, and never expose them to React.

---

## 3. Running the Backend

```powershell
cd C:\Users\Avani\Documents\workspace-spring-tools-for-eclipse-5.0.1.RELEASE\Startup_Idea_validation
.\mvnw.cmd spring-boot:run
```

Run tests:

```powershell
.\mvnw.cmd -o test
```

---

## 4. Postman Endpoints & Examples

### A. Combined Market Research Search
- **Method & URL:** `POST http://localhost:8080/api/market/research/search`
- **Headers:** `Content-Type: application/json`
- **Body (`raw` → `JSON`):**
```json
{
  "idea": "Online grocery delivery platform",
  "keywords": ["grocery delivery", "online grocery", "quick commerce"],
  "country": "IN",
  "sources": ["BRAVE", "TAVILY", "HACKER_NEWS", "STACK_EXCHANGE"],
  "searchDepth": "basic",
  "maxResultsPerProvider": 5
}
```
- **Example Response (`200 OK`):**
```json
{
  "queryId": 1,
  "idea": "Online grocery delivery platform",
  "country": "IN",
  "cached": false,
  "totalResults": 10,
  "successfulProviders": ["HACKER_NEWS", "STACK_EXCHANGE"],
  "failedProviders": [
    { "provider": "BRAVE", "status": "MISSING_API_KEY", "resultCount": 0, "message": "BRAVE_API_KEY environment variable is not set" },
    { "provider": "TAVILY", "status": "MISSING_API_KEY", "resultCount": 0, "message": "TAVILY_API_KEY environment variable is not set" }
  ],
  "providerResults": { "...": [] },
  "dataAccuracyNote": "Results reflect external provider outputs at retrieval time..."
}
```

### B. Individual Provider Test Endpoints
- **Brave:** `GET http://localhost:8080/api/market/research/providers/brave?query=quick%20commerce%20india&country=IN&count=5`
- **Tavily:** `GET http://localhost:8080/api/market/research/providers/tavily?query=quick%20commerce%20india&searchDepth=basic&maxResults=5`
- **Hacker News:** `GET http://localhost:8080/api/market/research/providers/hacker-news?query=startup&feed=topstories&limit=5`
- **Stack Exchange:** `GET http://localhost:8080/api/market/research/providers/stack-exchange?query=grocery%20inventory&site=stackoverflow&limit=5`
- **Search History:** `GET http://localhost:8080/api/market/research/history`
