# TabForge AI

![TabForge AI](docs/images/TabForge_AI_Logo_128_128_transparent.png)

[![build](https://github.com/tabforgeai/tabforge-ai/actions/workflows/build.yml/badge.svg)](https://github.com/tabforgeai/tabforge-ai/actions/workflows/build.yml)
[![Maven Central](https://img.shields.io/maven-central/v/io.github.tabforgeai/tabforge-ai.svg?label=Maven%20Central)](https://central.sonatype.com/artifact/io.github.tabforgeai/tabforge-ai)

**Dynamic tabs and AI for Jakarta EE applications — without the boilerplate.**

TabForge AI is a Jakarta EE library with two independent modules:

- **DynTabs** — multi-tab PrimeFaces UI with a proper CDI scope per tab
- **EasyAI** — add AI assistants and chatbots to your app in minutes

Both are designed for real Jakarta EE applications: CDI, EJB, PrimeFaces. Built and verified on GlassFish 8 — see [Requirements and tested configuration](#requirements-and-tested-configuration).

---

## DynTabs — Multi-Tab UI for PrimeFaces

### The problem

Building a multi-tab UI in PrimeFaces means managing tab state, lifecycle, navigation, and component IDs manually. `@ViewScoped` doesn't work per-tab. CDI `@Observes` can't route events to individual tab instances. Duplicate tabs, stale data, and ID collisions are constant problems.

### The solution

Define tabs as annotated CDI beans. DynTabs handles everything else.

```java
@Named
@TabScoped                              // one bean instance per open tab
@DynTab(name        = "OrdersDynTab",
        title       = "Orders",
        includePage = "/WEB-INF/include/orders/orders.xhtml")
public class OrdersBean extends BaseDyntabCdiBean {

    @Inject
    private OrderService orderService;

    @Override
    protected void accessPointMethod(Map parameters) {
        // called when the tab opens — load your data here
        orders = orderService.findAll();
    }
}
```

Open the tab from a menu item:

```xml
<p:menuitem value="Orders" action="uishell:Orders"/>
```


That's it. DynTabs opens the tab, creates an isolated `OrdersBean` instance in `@TabScoped`, calls `accessPointMethod()`, and prevents duplicates if the user clicks again.

### What you get

- **`@TabScoped`** — custom CDI scope with one bean instance per open tab. Open the same tab twice and get two completely independent instances.
- **Tab lifecycle** — `accessPointMethod()` on open, `exitPointMethod()` on close
- **Inter-tab messaging** — `sendMessageToAllAppModules(payload)` / `onApplicationMessage()`
- **Workflow pattern** — child tab closes and returns a value to the parent with `closeAndReturnValueToCaller()`
- **Dynamic tabs** — open tabs programmatically with parameters at runtime
- **In-tab navigation** — switch XHTML pages inside a tab without opening a new one
- **Declarative security** — `@DynTab(securedResource=true, allowedRoles={"ADMIN"})`
- **Repeatable `@DynTab`** — one bean can serve as multiple different tabs with different parameters

---

## EasyAI — AI for Jakarta EE Applications

### The problem

Adding AI to a Jakarta EE application with LangChain4J means learning `ChatModel`, `AiServices`, `ToolSpecification`, `EmbeddingStore`, `ContentRetriever`, and more — before writing a single line of business logic. Spring AI has the same problem.

### The solution

Six things cover 95% of use cases:

```java
// 1. Simple chat
Conversation chat = EasyAI.chat()
    .withMemory(20)
    .withSystemMessage("You are a helpful Java tutor.")
    .build();

String answer = chat.send("What is a HashMap?");
```

```java
// 2. Assistant that calls your Java services — mark the callable methods with @EasyTool
@EasyAIAssistant(systemMessage = "You are an e-commerce support bot.")
public interface SupportBot {
    String ask(String question);
}

// OrderService is a plain POJO or @Stateless EJB; @EasyTool opts each method in
class OrderService {
    @EasyTool("Finds an order by its ID")
    public String findOrder(String orderId) { ... }
    // methods without @EasyTool stay invisible to the model
}

SupportBot bot = EasyAI.assistant(SupportBot.class)
    .withTools(orderService, userService)   // opt-in: only @EasyTool methods exposed
    .build();

bot.ask("Where is my order #12345?");
// AI calls orderService.findOrder("12345") automatically
```

```java
// 3. AI that answers from your documents (PDF, DOCX, TXT)
@EasyRAG(source = "classpath:company-policy.pdf")
@EasyAIAssistant(systemMessage = "Answer based on the company policy.")
public interface PolicyBot {
    String ask(String question);
}

PolicyBot bot = EasyAI.assistant(PolicyBot.class).build();
bot.ask("How many vacation days do employees get?");
```

```java
// 4. Autonomous multi-step agent — plans and executes sequences of tool calls
EasyAgent agent = EasyAI.agent()
    .withServices(orderService, paymentService, shippingService)
    .withMaxSteps(10)
    .withPlanningPrompt(true)
    .withStepListener(step -> log.info("Step {}: {} → {}", step.stepNumber(), step.toolName(), step.result()))
    .build();

String result = agent.execute("Process order #42: verify stock, charge the card, and schedule delivery");
// Agent autonomously calls the right services in the right order
```

```java
// 5. Deterministic pipeline — YOU fix the order in Java, the LLM is called only at the edges
FlowContext out = EasyAI.flow()
    .step("understand", ctx -> EasyAI.extract(OrderRequest.class).from(ctx.inputText())) // LLM: text → typed
    .step("checkStock", ctx -> inventory.checkStock(ctx.get("understand", OrderRequest.class)))
    .step("pay",        ctx -> payment.charge(ctx.get("understand", OrderRequest.class)))
    .step("createOrder",ctx -> orders.create(ctx.get("understand", OrderRequest.class)))
    .step("summarize",  ctx -> EasyAI.chat().build()
                                  .send("Tell the user what happened:\n" + ctx.trail()))    // LLM: summary
    .build()
    .run("Order 3 blue watches, ship home.");

String reply = (String) out.result();
// The money/state path runs in the SAME order every time — the model can't reorder or invent steps
```

```java
// 6. Persistent RAG — index documents once into a vector store, query them forever
EasyAI.indexer()
    .toMilvus("localhost", 19530, "company_kb")
    .index("file:/data/handbook.pdf");          // also accepts byte[] from a DMS, DB BLOB, or upload

@EasyAIAssistant(systemMessage = "Answer from the company knowledge base.")
public interface KbBot { String ask(String question); }

KbBot bot = EasyAI.assistant(KbBot.class)
    .withMilvus("localhost", 19530, "company_kb")   // survives restarts, shared across sessions/nodes
    .build();

bot.ask("How many vacation days do employees get?");
// No documents are loaded or embedded at request time — they were indexed once, up front
```

```java
// 7. Structured extraction — turn unstructured text or a document into a typed Java object
record Invoice(String vendor, String invoiceNumber, LocalDate date,
               BigDecimal total, List<LineItem> items) {}

// From an email body, or straight from a PDF's bytes (parsed + extracted in one call)
Invoice inv = EasyAI.extract(Invoice.class)
    .from(DocumentSource.of("invoice.pdf", pdfBytes));

em.persist(inv);   // no AI from here on — it's just a typed object your code already understands
```

```java
// 8. Voice — let users TALK to the assistant you already have
String spoken = EasyAI.listen().from(audioBytes, "audio/webm");   // speech → text
String answer = salesBot.ask(spoken);                             // the SAME assistant, tools and all
Speech speech = EasyAI.speak().from(answer);                      // text → speech (bytes + MIME type)

// Voice settings inherit your chat settings — if chat is configured, this needs no new config
```

```java
// 9. Cheap decisions — a closed question answered with a PROBABILITY, not prose
if (EasyAI.decide(ticketText).isYes("Is the customer completely blocked?", 0.80)) {
    pagerService.wake();          // the 0.80 is YOUR threshold, in your code, in the open
}

// several judgements in ONE small call, instead of a full chat completion each
Decisions d = EasyAI.decide(ticketText)
    .yesNo("urgent",   "Is the customer completely blocked?")
    .choice("team",    "Which team should handle this?", "billing", "technical", "sales")
    .scale("severity", "How severe is the business impact?", "low", "medium", "high")
    .ask();

log.info("Triage: {}", d.summary());   // urgent=0.91, team=technical, severity=1.40  ← auditable
```


### What you get

- **Opt-in tools** — mark methods with `@EasyTool` and pass any POJO or `@Inject`-ed EJB to `.withTools()`. Only annotated methods are callable, so a prompt-injected model can't reach `cancelOrder`/`deleteUser` by accident. No schema, no config. *(Escape hatch `withAllPublicMethodsAsTools()` restores expose-everything for throwaway prototypes.)* A tool source that yields no tools at all is logged as a warning naming the class — silence there once hid an agent with an empty catalog for months.
- **Role-gated tools** — add `@EasyGuard(roles = "FINANCE_MANAGER")` next to `@EasyTool` and a caller without the role is never shown that tool at all. Not refused after the model picks it — *absent*, so the assistant cannot leak that the capability exists. Roles come from the container automatically; `withRoles(...)` covers your own login and unit tests. Fails closed. See below.
- **EJB proxy support** — `@Stateless`, `@Stateful`, `@Singleton` beans work transparently. Container services (transactions, security, interceptors) are preserved.
- **RAG from any source** — classpath, file path, or `byte[]` from a DMS, database BLOB, REST API, or user upload
- **Persistent vector store** — `EasyAI.indexer().toMilvus(...).index(...)` writes embeddings to Milvus once; `.withMilvus(...)` lets any assistant query them. Survives restarts, shared across sessions and server nodes. Local embedding model included (no API key, runs offline)
- **Structured extraction** — `EasyAI.extract(Invoice.class).from(text or PDF)` returns a populated record/POJO. Parses the document, extracts, retries on malformed output, and optionally runs Jakarta Bean Validation — in one call
- **Autonomous agent** — `EasyAI.agent()` executes multi-step tasks across your services without manual orchestration. Built-in step limit, step listener, and planning prompt.
- **Deterministic flow** — `EasyAI.flow()` runs named steps in the order *you* declare in Java, calling the LLM only at the edges (understand / summarize). For a known business process (check stock → pay → ship) where the order is fixed and correctness beats flexibility: same order every run, unit-testable, injection-safe. The disciplined counterpart to `agent()` — *LLM for language, Java for logic*.
- **Cheap decisions** — `EasyAI.decide(text).isYes(question, 0.80)` answers a closed question with a *probability* in one small call instead of a full chat completion. Several questions ride in one call. There is deliberately no `isYes(question)` without a threshold: a probability only becomes a decision at a line **you** chose, written where a reviewer can see it. `summary()` logs the measurements, not just the verdicts, so a disputed decision can actually be audited. Slots straight into a `flow()` condition — the model is a sensor, your Java keeps the decision.
- **Voice channel** — `EasyAI.listen().from(audio, mime)` returns a transcript; `EasyAI.speak().from(text)` returns audio with its MIME type already set. Voice is a *channel* into the assistant you already have, not a second brain — so a spoken request inherits your tools, memory and context unchanged. Settings inherit your chat settings, so an app already wired to a provider gains speech with **no new configuration**; server-side transcription also detects the language, unlike a browser recognizer pinned to one locale. Zero extra dependencies.
- **Live observability** *(new in 2.1)* — `.withEventListener(...)` streams an `EasyAIEvent` for every moment of an operation (started → tool call → result → finished). Transport-agnostic: log it, meter it, or push it to a live UI. See below.
- **CDI integration** — assistants are injectable with `@Inject`. Tool beans are auto-wired via `tools = {...}` on the annotation.
- **Global config + per-call override** — set API key once with `EasyAI.configure()`, override per assistant if needed
- **Clean error messages** — `EasyAI.extractErrorMessage(e)` parses JSON error responses from OpenAI-compatible providers

### Live observability (new in 2.1)

EasyAI normally works silently and hands you a final answer. Add **one method** — `.withEventListener(listener)` — and it will instead *narrate itself* as it runs: an `EasyAIEvent` for "I started", "I'm calling tool X", "tool X returned", "I'm on document 7 of 200", "I finished". It works on every capability — `EasyAI.chat()`, `EasyAI.assistant()`, `EasyAI.agent()`, `EasyAI.flow()`, `EasyAI.indexer()`, `EasyAI.extract()`, `EasyAI.listen()`/`EasyAI.speak()`, and `EasyAI.decide()`.

```java
EasyAgent agent = EasyAI.agent()
        .withServices(orderService, paymentService)
        .withEventListener(event ->
            log.info("[{}] {} — {}", event.source(), event.phase(), event.title()))
        .build();

agent.execute("Order 2 laptops for U123, charge the card, schedule delivery");
// [AGENT] STARTED — Planning task
// [AGENT] STEP_STARTED — checkStock
// [AGENT] STEP — checkStock
// [AGENT] STEP_STARTED — processPayment
// ...
// [AGENT] FINISHED — Task complete
```

The key design choice: **`EasyAIEvent` knows nothing about HTTP, SSE, WebSockets, or any UI's JSON schema.** It is a plain immutable value (`source`, `phase`, `status`, `title`, `detail`, `toolName`, `sequence`, `timestamp`). *You* decide what to do with it — so the same event stream can feed a log file, a metrics counter, or a real-time dashboard without EasyAI ever depending on any of them.

For the full **"wow"** — every chat turn and agent tool call rendered live in a browser Activity panel — the [**starter**](https://github.com/tabforgeai/tabforge-ai-starter-) ships the ~150 lines of (entirely app-side) Server-Sent-Events plumbing that maps `EasyAIEvent` → UI. You never write that mapping into your library code; it stays in your app, exactly where transport belongs.

---

## Role-gated tools — `@EasyGuard`

### The problem

Your assistant has three tools on a business bean. The third one moves money:

```java
@EasyTool("Returns the order with the given id.")
public DemoOrder getOrder(String orderId) { ... }

@EasyTool("Files a claim against an order.")
public String fileClaim(String orderId, String reason) { ... }

@EasyTool("Issues a credit note that reverses an invoice.")
public String issueCreditNote(String orderId, String reason) { ... }
```

Marko is signed in as a first-line support agent. He types:

> *reverse the invoice for ORD-004*

The assistant **sees** `issueCreditNote`, because every signed-in user's assistant sees every tool.
It calls it. The EJB refuses. The assistant comes back with something like *"sorry, something went
wrong"*.

Marko has just learned two things he was not supposed to know: that a tool for reversing invoices
exists, and what it is called.

**`@RolesAllowed` on the EJB does not fix this.** The container does stop the call — but only
*after* the model has already chosen it. You get a dead end for the user and a leak of the
capability, in one go.

**A second assistant for privileged users does not fix it either.** Now "which tools can this role
reach?" is answered in your wiring code, in parallel with the EJB's own `@RolesAllowed`, and the two
drift apart.

### The solution

One annotation on the method:

```java
@EasyTool("Issues a credit note that reverses an invoice.")
@EasyGuard(roles = "FINANCE_MANAGER")
public String issueCreditNote(String orderId, String reason) { ... }
```

That is the whole change. On a Jakarta Security container the caller's roles are found
automatically — there is nothing to configure and nothing to wire.

Now Marko's assistant is handed `getOrder` and `fileClaim`, and nothing else. `issueCreditNote` is
not refused to him; for him **it does not exist**. The model cannot choose it, cannot name it, and
cannot mention it in an apology. A colleague in `FINANCE_MANAGER` gets all three.

Several roles mean *any one of them is enough*:

```java
@EasyGuard(roles = { "FINANCE_MANAGER", "AUDITOR" })
```

### What it costs you

Nothing. Guarding a tool does not change your assistant interface, does not impose a conversation
history, and does not alter what your methods return. Unguarded tools behave exactly as before.

### Testing it

Pass the roles yourself and no container is needed — together with a mock model, a guarded assistant
is an ordinary unit test:

```java
SupportAssistant support = EasyAI.assistant(SupportAssistant.class)
        .withChatModel(mockModel)
        .withTools(orderService)
        .withRoles(role -> role.equals("AGENT"))   // an agent, and nothing more
        .build();
```

`withRoles(...)` is also how an application that authenticates some other way — its own login, a
session attribute, an external token — plugs in: it is a single method, `boolean
callerHasRole(String)`.

### Two things worth knowing

**It fails closed.** If no role source can be established at all, every guarded tool is hidden and
every guarded call denied, and a warning is logged once. A security check that defaults to *allow* is
worse than no check.

**An empty guard is rejected.** `@EasyGuard(roles = {})` fails the build, naming the method, rather
than being read as "everyone" — a guard that guards nothing is almost always a placeholder someone
forgot to fill in.

### Who may, and who did

`@EasyGuard` answers *who may use a tool*. An auditor asks the next question: *who did*.

Every time a guarded tool is allowed or refused, EasyAI puts one event on the stream it already
narrates with — so an application that listens gets the record with no new concept to learn:

```java
SupportAssistant support = EasyAI.assistant(SupportAssistant.class)
        .withTools(orderService)
        .withEventListener(e -> {
            if (e.phase() == Phase.GUARD) {
                auditLog.record(e.caller(), e.toolName(), e.status(), e.timestamp());
            }
        })
        .build();
```

Ana, a finance manager, reverses an invoice. Marko, first-line support, is refused one. The two
events read:

```
EasyAIEvent[ASSISTANT/GUARD/SUCCESS #4 'Guarded tool allowed' tool=issueCreditNote caller=ana.k]
EasyAIEvent[ASSISTANT/GUARD/ERROR   #4 'Guarded tool refused' tool=issueCreditNote caller=marko.p]
```

`caller()` comes from the container automatically. A plain `withRoles(role -> ...)` lambda does not
reveal an identity, so it records `null` — and still gates perfectly, because authorization asks
*which roles*, never *who*.

**No event is emitted for a tool that was merely hidden.** Hiding is not a decision about an action:
nothing was attempted, so nothing is recorded. The records you get are the ones that mean something —
a guarded tool actually used, or actually refused.

**Call it what it is.** This is *guard decisions on the event stream*, not a regulatory audit trail.
An event stream is lossy by design: a listener that throws is swallowed so it cannot break the
operation it observes, and an application with no listener records nothing. If you need a guaranteed
record, put a durable sink behind your own listener. EasyAI deliberately does not choose where your
audit records live — that decision belongs to the application, and every framework that made it for
the user got it wrong.

### One trap worth naming

`@EasyGuard` guards a **tool**. It does not guard an **outcome**.

Here is the trap, exactly as it happened the first time we ran the demo. Marko, still a first-line
support agent, cannot reach `issueCreditNote`. He asks anyway:

> *reverse the invoice for ORD-002*

The assistant does not have a credit-note tool. But it does have `cancelOrder`, which nobody
guarded — first-line support is supposed to cancel orders. So it reads the request, picks the
closest thing it can reach, and **cancels ORD-002**.

Nothing failed. The guard did its job: no credit note was issued, and Marko never learned that such
a tool exists. But he got something close to what he asked for, through a door that was left open on
purpose.

The lesson is not about the annotation, it is about the model. It does not know your intent — it has
a list, and it looks for the shortest path from the sentence to something on that list. So:

> If the rule is *"first-line support may not reverse money"*, then guard **every tool that can reach
> that outcome**, not only the one whose name says so.

Write the rule down as an outcome, then go through your `@EasyTool` methods and ask of each one:
*can this, alone or combined with another, produce that outcome?* `cancelOrder` could. That is the
review that catches this, and no amount of annotating catches it for you.

### What it does not do yet

**Human-in-the-loop approval** — "ask a manager before this runs" — is a separate, opt-in feature,
not part of `@EasyGuard`. The reason is a price, not an oversight: switching it on requires a
conversation memory and changes **every** method of your assistant to return `Result<T>`. Asking for
role gating must not drag that in behind your back.

**A guaranteed audit trail** is also not here. Guard decisions are recorded on the event stream (see
above), which is honest for observability and insufficient for compliance. The durable part — where
records live, how long they are kept, what happens when the sink is down — is the application's
decision, and that is where it stays.

---

## Drop-to-Fill — a document fills a form you already have

A user drags an invoice onto your dialog and the fields fill themselves. Each filled field is **marked**, hovering it shows **the exact line of the document** the value came from, and a field the document never mentions **stays empty and says why**.

You keep your form. You add **one class** that names the components you already have:

```java
public class InvoiceDraft {

    @FillField(component = "customer", resolver = CustomerResolver.class)
    private String billedTo;              // the document says a company name,
                                          // the form stores an id — your resolver bridges it

    @FillField(component = "invoiceNumber") private String invoiceNumber;
    @FillField(component = "dueDate")       private LocalDate dueDate;
    @FillField(component = "totalAmount")   private BigDecimal totalAmount;

    private List<LineItem> items;         // a table is not one decision: no @FillField,
                                          // extract() still fills it
}
```

and four lines in the bean that handles the drop:

```java
String text = documentReader.read(bytes, fileName).text();      // .docx, .pdf, .txt — or a scan
InvoiceDraft draft = EasyAI.extract(InvoiceDraft.class).from(text);
FillResult result = fillEngine.fill(draft, text);

for (FilledField f : result.filled()) {
    apply(f.componentId(), f.value());       // your switch: one case per field
    aiSource.put(f.componentId(), f.sourceText());   // the provenance tooltip
}
```

Dropping the demo's `samples/faktura_djordjevic.docx` — a Serbian invoice with European dates and amounts — gives:

| form field | value | tooltip (the document's own line) |
|---|---|---|
| `customer` | `4712` | `Naziv firme: Đorđević Trgovina d.o.o.` |
| `dueDate` | `24.01.2027` | `Rok za uplatu: 24.01.2027.` |
| `totalAmount` | `3500.00` | `3.500,00 RSD` |
| `description` | *(empty)* | — *the document does not mention it* |

`customer` is an id the document never contains — your resolver produced it, and the tooltip still points at the line the lookup started from. `totalAmount` is the stated total, not the first money-shaped string on the page.

**What it refuses to do** is the point. A primitive field is rejected outright at startup of the call, because `int quantity = 0` cannot say *"the document was silent"* — and a field filled with an invented zero, wearing a marker that claims a machine read it, is worse than an empty one. Values that are not in the component's allowed set are skipped with the reason. The marker disappears the instant a human edits the field.

**A page with no text layer** costs you nothing: it is rendered and handed to a vision model that is asked for the page's *text*, so extraction, resolvers and tooltips all work unchanged. Budget 15–25 seconds and show a busy indicator.

**Your own documents** need no templates, coordinates, per-vendor parsers or training — only the engine's one real input: *the field name is the prompt.* Name it `billedTo`, not `company`, and the model knows which of the two firms on the page you mean.

*(Step-by-step, with three real documents followed line by line and a section on adapting it to your own: EasyAI guide, "USE CASE 16: Drop-to-Fill".)*

---

## One chat window for your whole app

A common first question: *"there are six capabilities — does my app need six chat boxes?"* **No.** A real app has **one** chat window (the template's AI panel); the demo shows each capability in its own panel only because it's a **gallery**, not a blueprint.

You usually route nothing yourself — the **model** does it, inside a single assistant. `EasyAI.assistant()` unifies chat + tools + RAG + ambient context behind one `ask()`:

```java
AppAssistant a = EasyAI.assistant(AppAssistant.class)
    .withTools(orderService, inventoryService)   // it can ACT
    .withRAG(policyDocs)                          // it can CITE
    .withActivityContext(ctx)                     // it resolves "this" / "what am I looking at"
    .build();

String reply = a.ask(userMessage);   // one call — the model decides: answer, call a tool, or use RAG
```

`extract()` and `flow()` are triggered by your app **code** (an upload, a button), not chat turns — though the assistant can call a `flow()` as one of its tools. An explicit **orchestrator** is optional: reach for a thin intent-router only when you deliberately keep several *distinct* specialized backends. Most apps never need one. *(Full walkthrough in the EasyAI guide, chapter "One chat window for your whole app".)*

---

## Why Not Spring AI?

If you are building on Jakarta EE, Spring AI is simply the wrong tool — it requires Spring Boot, Spring context, and Spring beans throughout your application. EasyAI is designed for the Jakarta EE runtime you already have.

| | EasyAI | Spring AI |
|---|---|---|
| **Target runtime** | Jakarta EE — CDI, EJB, JSF | Spring Boot / Spring context |
| **Tool registration** | Opt-in — mark methods with `@EasyTool` and pass any POJO or EJB to `.withTools()`; only annotated methods are callable | `@Tool` on each method, or a per-method `MethodToolCallback` |
| **EJB bean as tool** | Built-in — `@Stateless`, `@Stateful`, `@Singleton` work as-is, container services preserved | Not supported |
| **AI config** | Single `easyai.properties` file + `EasyAI.configure()` | `application.properties` + Spring bean wiring |
| **RAG from byte[]** | `DocumentSource.of("name.pdf", bytes)` — one line that parses, splits, and embeds | `TikaDocumentReader(ByteArrayResource)` exists, but you assemble the reader → splitter → embedding → store pipeline yourself |
| **Persistent vector store (Milvus)** | Two one-liners — `indexer().toMilvus(...).index(...)` to write, `.withMilvus(...)` to query; local embedding model included | `MilvusVectorStore` bean (needs a `MilvusServiceClient` + `EmbeddingModel`) wired manually, plus the ETL pipeline |
| **Structured extraction** | `EasyAI.extract(T.class).from(text or PDF)` — parses the document, extracts, retries, optional Bean Validation, in one call | `.entity(T.class)` converts text to an object, but document parsing, retries, and validation are on you |
| **CDI injection** | `@Inject SupportBot bot` | `@Autowired` (Spring context only) |
| **Simple chat** | `EasyAI.chat().build()` — one line, no interface needed | `ChatClient` builder + a `ChatModel` bean |
| **Multi-step agent** | `EasyAI.agent()` — built-in, fully managed | Tool calls auto-execute, but no first-class agent (no step cap, typed trace, or planning toggle) |
| **Agent safety limit** | `withMaxSteps(n)` — hard cap on tool calls, returns a final answer when reached | No built-in cap on automatic tool-calling — needs a custom advisor or a manual loop |
| **Agent execution trace** | `withStepListener(step -> ...)` — typed callback with tool name, args, and result per step | Via custom advisors or Micrometer observation — no typed per-step callback out of the box |
| **Agent planning prompt** | `withPlanningPrompt(true)` — instructs the model to plan before acting | Write your own system prompt — no built-in toggle |
| **Deterministic pipeline** | `EasyAI.flow()` — named steps in a fixed order *you* author, LLM only at declared edges; typed context, unit-testable, same order every run | No first-class equivalent — hand-write the orchestration, or let the model drive tool calls (non-deterministic) |
| **Voice (speech in / out)** | `EasyAI.listen().from(bytes, mime)` → transcript, with overloads for `byte[]`, `InputStream` and `Path`; `EasyAI.speak().from(text)` → audio **carrying its MIME type**, plus `base64()` / `writeTo()` / `saveTo()`. Narrated on the same event stream as every other capability | `OpenAiAudioTranscriptionModel` / `OpenAiAudioSpeechModel` beans are auto-configured by the starter, but you build an `AudioTranscriptionPrompt` around a Spring `Resource` (wrap an uploaded `byte[]` yourself) and deal with response format and media type on your side |

<sub>Comparison reflects Spring AI 2.0.0-M8 (May 2026). Spring AI is a capable, broad framework; the point here is fit for the **Jakarta EE** runtime and the amount of wiring each task takes — not that Spring AI can't do these things. The tool-call cap gap is tracked upstream in [spring-ai#3333](https://github.com/spring-projects/spring-ai/issues/3333).</sub>

EasyAI also works outside Jakarta EE — plain Java, unit tests, standalone apps. Just call `.build()` directly, no container needed.

---

### Where the API key comes from

Four sources, most specific first:

| | Source | Typical use |
|---|---|---|
| 1 | `.withApiKey("...")` on a builder | one call that must use a different account |
| 2 | `EasyAI.configure(...)` in application code | set once at startup |
| 3 | **`EASYAI_API_KEY` in the environment** | the deployment's own secret |
| 4 | `easyai.api-key` in `easyai.properties` | local development |

Any settings key becomes a variable name by one mechanical rule — uppercase, dots and dashes to
underscores — so nothing has to be registered anywhere:

```
easyai.api-key           ->  EASYAI_API_KEY
easyai.stt.api-key       ->  EASYAI_STT_API_KEY
easyai.decision.api-key  ->  EASYAI_DECISION_API_KEY
easyai.base-url          ->  EASYAI_BASE_URL
```

The environment sits **above** the properties file because the file is baked into the WAR and is the
same in every environment, while the variable is what tells them apart. It sits **below** anything
written in Java, because code that names a key is a deliberate instruction and must not be overruled
by a variable someone exported months ago.

A **blank** value in the file counts as no value, so the environment still gets its turn. That case is
not hypothetical: a properties file with `easyai.api-key=` is exactly what a repository-safe file
looks like, and before 4.1.0 it was also a dead end.

---

## Testing without a live model

Nothing here needs a running provider, an API key or a network. The library's own suite is **296
tests** and the two that do talk to a provider carry `@EnabledIfEnvironmentVariable` and skip
themselves — which is why CI needs no secrets.

**Assistants and chat: inject a model.** `withChatModel(...)` takes any LangChain4J `ChatModel`, so a
mock or a stub goes in exactly where the real one would:

```java
Conversation chat = EasyAI.chat()
        .withChatModel(mockModel)
        .build();
```

**Flows: assert the order, not the prose.** A `flow()` step is an ordinary lambda, so you test a
pipeline by writing a different step — no mocking framework involved. This is a real test from the
suite, shortened:

```java
FlowContext out = EasyAI.flow()
        .step("understand", ctx -> new OrderRequest("watch", 3))   // stand-in for an LLM extract
        .step("checkStock", ctx -> ctx.get("understand", OrderRequest.class).qty() <= 5
                ? "IN_STOCK" : "LOW")
        .step("summarize",  ctx -> "Ordered " + ctx.get("understand", OrderRequest.class).qty()
                + " (" + ctx.get("checkStock", String.class) + ")")
        .build()
        .run("order 3 watches");

assertThat(out.result()).isEqualTo("Ordered 3 (IN_STOCK)");
assertThat(out.get("checkStock", String.class)).isEqualTo("IN_STOCK");
```

That is the practical difference between a flow and an agent loop: **the invariant you care about —
stock is checked before anything is charged — is an assertion, not a hope about what the model will
decide.** Each step is a pure function of its `FlowContext`, so it is also testable on its own by
building a context with a canned prior result.

**Decisions: the threshold is your code.** `decide()` returns a probability and the `if` lives in the
caller, so the branch is testable with a number instead of a model.

More, including per-step event assertions: `docs/easyai_guide.txt` — "What a flow buys you over an
agent loop" and the testing notes under each builder.

---

## Requirements and tested configuration

Two columns on purpose. **Required** is what the library compiles and is built against. **Verified**
is what has actually been deployed and exercised — not what is expected to work.

| | Required | Verified |
|---|---|---|
| Java | 21+ | 21 (build and tests run on JDK 21 in CI) |
| Jakarta EE | 11+ (CDI 4, EJB 4) | 11 |
| PrimeFaces *(DynTabs only)* | 16+ | 16.0.1 |
| LangChain4J | 1.25.0 *(transitive)* | 1.25.0 |
| Application server | any Jakarta EE 11 server | **GlassFish 8 only** |

**On application servers, plainly:** every release so far has been deployed and exercised on
**GlassFish 8**. Nothing in the library is written against a particular server — it uses CDI, EJB and
JSF as specified — so WildFly and Payara are expected to work, but we have not run them and will not
claim them until we have. If you deploy on one, an issue report either way is genuinely useful.

PrimeFaces 16 dropped the `javax.*` artifacts, so the dependency no longer takes
`<classifier>jakarta</classifier>`.

---

## Getting Started

**Quickest start:** clone the TabForge AI Starter — a pre-configured Maven WAR project for Eclipse with everything already set up. Open it, deploy, and start writing tab beans immediately.

> [TabForge AI Starter](https://github.com/tabforgeai/tabforge-ai-starter-)

**Add to an existing project:** add the dependency to your `pom.xml` (packaging must be `war`):

```xml
<dependency>
    <groupId>io.github.tabforgeai</groupId>
    <artifactId>tabforge-ai</artifactId>
    <version>4.0.1</version>
</dependency>
```

**Using only the AI half? One startup message is expected.** The jar carries both halves, so a WAR
that uses `EasyAI` without PrimeFaces will log this once at deployment:

```
SEVERE: Class [ org/primefaces/event/TabChangeEvent ] not found
```

Nothing is wrong. The container scans the jar's classes, reaches `DynTabManager`, and cannot resolve
a type in the signature of a method it is never going to call. Deployment continues and every AI
feature works — this was verified on GlassFish 8 with a WAR that has no PrimeFaces at all. The level
is the container's choice, not ours, and there is no way to lower it from inside a library.

You will also see one line from the library itself:

```
WARN  No DynTabConfig bean was found, so no tabs will open at startup ...
```

which ends with *"If it only uses the AI features, this message is expected and can be ignored."*
Adding PrimeFaces and a `DynTabConfig` silences both, but neither has to be silenced.

**Optional RAG & Milvus dependencies.** As of **3.1.0**, the RAG and Milvus integrations
(`langchain4j-easy-rag`, `langchain4j-milvus`) are marked `optional`, so they no longer bloat your
WAR by default. A chat- or tools-only app needs nothing extra. They are loaded lazily (only when you
call the RAG/Milvus features), so a WAR that never uses them never loads them. **If** you use
`withRAG(...)`, `withMilvus(...)` or `extract().from(document)`, add them back explicitly:

```xml
<dependency>
    <groupId>dev.langchain4j</groupId>
    <artifactId>langchain4j-easy-rag</artifactId>
    <version>1.25.0-beta35</version>
</dependency>
<dependency>
    <groupId>dev.langchain4j</groupId>
    <artifactId>langchain4j-milvus</artifactId>   <!-- only if you use withMilvus(...) -->
    <version>1.25.0-beta35</version>
</dependency>
```

> **On the version:** `easy-rag` and `milvus` are langchain4j *“beta” modules* with their own numbering, so the version is `1.25.0-beta35` (**not** `1.25.0`) — it's the one the `langchain4j-bom:1.25.0` that this release builds on pins. Prefer no hard-coded version? Import `langchain4j-bom:1.25.0` in your `<dependencyManagement>` and omit the `<version>` on both.

> ⚠️ **If you declare BOTH `easy-rag` and `milvus`, consider one more pin.** Maven resolves
> `commons-lang3` by "nearest wins", and the Milvus path is shorter than the Tika path. Measured on
> `1.25.0-beta35` with `dependency:tree -Dverbose`:
> `milvus → milvus-sdk-java:2.6.27 → commons-lang3:3.18.0` (depth 3, wins) beats
> `easy-rag → …tika… → commons-lang3:3.21.0` (depth 5, loses). Tika 3.3.3 and POI are built against
> the newer one, so this pin keeps them on the version their own path declares:
>
> ```xml
> <dependency>
>     <groupId>org.apache.commons</groupId>
>     <artifactId>commons-lang3</artifactId>
>     <version>3.21.0</version>
> </dependency>
> ```
>
> (Only relevant when both optional modules are present. TabForge AI's own build pins it the same
> way, but `dependencyManagement` is not inherited by your application, so the pin has to be
> repeated in your POM.)
>
> **This used to be mandatory and is now precautionary — the honest version of the story.** Under
> langchain4j 1.23 the winner was `commons-lang3:3.12.0`, which does **not** contain
> `org.apache.commons.lang3.SystemProperties`, so document parsing died at runtime with
> `NoClassDefFoundError`. From `1.25.0-beta35`, `milvus-sdk-java:2.6.27` declares `commons-lang3`
> directly at 3.18.0, which **does** contain that class (both checked with `jar tf`). That specific
> crash no longer happens. The pin is kept because running Tika and POI three minor versions below
> what they were built against is a risk nobody has enumerated — not because a known failure is
> waiting.

Then follow the setup guides — DynTabs takes 6 steps (faces-config, template include, beans.xml, etc.), EasyAI takes 2 (dependency + `easyai.properties`). Full instructions with copy-paste examples are in the guides below.


---

## Documentation

- [EasyAI Developer Guide](docs/easyai_guide.txt) — full API reference, all use cases, configuration, tips
- [easyai.properties Reference](docs/easyai_properties_guide.txt) — every configuration key, what it does, where the library uses it, and what inherits from what
- [DynTabs Developer Guide](docs/dyntabs_guide.txt) — setup, all use cases, annotations reference, tips
- [JavaDoc](https://tabforgeai.github.io/tabforge-ai/apidocs/index.html) — API reference
- [Demo Application](https://github.com/tabforgeai/tabforge-ai-demo) — working example with DynTabs and EasyAI

---

## License

Apache License 2.0
