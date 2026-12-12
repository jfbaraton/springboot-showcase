import { provideHttpClient } from "@angular/common/http";
import "zone.js";
import { Optimizer } from "./optimizer";
import { History } from "./history";
import { bootstrapApplication } from "@angular/platform-browser";
import { Component, OnInit, ChangeDetectorRef } from "@angular/core";
import { CommonModule } from "@angular/common";
import { FormsModule } from "@angular/forms";

@Component({
  selector: "app-root",
  standalone: true,
  imports: [CommonModule, FormsModule, Optimizer, History],
  template: ` <header>
      <div class="wrap">
        <span class="brand">STOCK <small> / trading</small></span
        ><a href="/oauth2/authorization/google" *ngIf="!user"
          >Sign in with Google →</a
        >
        <div *ngIf="user" class="account-menu">
          <nav class="app-nav" aria-label="Main navigation">
            <a href="/" [attr.aria-current]="!robotPage && !optimizerPage && !historyPage ? 'page' : null">Portfolio</a>
            <a href="/?page=robots" [attr.aria-current]="robotPage ? 'page' : null">Robot accounts</a>
            <a href="/?page=optimizer" [attr.aria-current]="optimizerPage ? 'page' : null">Window optimizer</a>
            <a href="/?page=history"
               [attr.aria-current]="historyPage ? 'page' : null">
              History
            </a>
          </nav><div class="account-identity"><span>Signed in as</span><strong>{{ user.name || user.email }}</strong></div><div class="account-identity"><span>Available credit</span><strong>{{ user.balance | currency: 'EUR' }}</strong></div><form ngNoForm method="post" action="/logout">
          <input type="hidden" name="_csrf" [value]="csrf" /><button
            class="link"
          >
            Log out
          </button>
        </form></div>
      </div>
    </header>
    <main>
      <div class="intro" *ngIf="!user && !robotPage && !optimizerPage && !historyPage">
        <div>
          <p class="eyebrow">YOUR TRADING SPACE</p>
          <h1>Make your next<br /><em>move count.</em></h1>
          <p>Follow the market and manage your portfolio in one place.</p>
        </div>
        <div class="balance">
          <span>AVAILABLE BALANCE</span
          ><strong>{{
            user ? (user.balance | currency: "EUR") : "€100.00"
          }}</strong
          ><small>{{ user ? "Your account" : "Starting balance" }}</small>
        </div>
      </div>
      <div class="notice" *ngIf="message">{{ message }}</div>
      <section *ngIf="!user" class="card welcome">
        <h2>Welcome to your portfolio</h2>
        <p>
          Sign in to manage your account, place orders, and create robot
          accounts.
        </p>
        <a class="primary" href="/oauth2/authorization/google"
          >Continue with Google →</a
        >
      </section>
      <section class="card recap" *ngIf="user && !robotPage && !optimizerPage && !historyPage">
        <p class="eyebrow">MARKET OVERVIEW</p><h2>Stock performance</h2>
        <p class="muted">Changes compare the latest USD price, when a value close enough in time can be found.</p>
        <div class="table-scroll"><table><thead><tr><th class="holdings-column">Owned shares</th><th>Stock</th><th>Latest USD</th><th>1 hour</th><th>1 day</th><th>1 week</th><th>1 month</th></tr></thead>
          <tbody><tr *ngFor="let row of recap" class="stock-row" tabindex="0" (click)="selectStock(row.symbol)" (keydown.enter)="selectStock(row.symbol)" (keydown.space)="$event.preventDefault(); selectStock(row.symbol)"><td class="holdings-column">{{holdings[row.symbol] || 0 | number:'1.0-6'}}</td><td><strong>{{row.symbol}}</strong><small>{{stockName(row.symbol)}}</small></td><td><ng-container *ngIf="row.price !== null; else missing">{{row.price | currency:'USD'}}<small>{{row.price_at | date:'dd/MM/yyyy HH:mm'}}</small></ng-container></td>
            <td *ngFor="let period of periods"><ng-container *ngIf="row.price !== null && row[period + '_price'] !== null; else missing"><span [class.positive]="change(row.price,row[period + '_price']) >= 0" [class.negative]="change(row.price,row[period + '_price']) < 0">{{change(row.price,row[period + '_price']) >= 0 ? '+' : ''}}{{change(row.price,row[period + '_price']) | number:'1.2-2'}}%</span><small>{{row[period + '_at'] | date:'dd/MM/yyyy HH:mm'}}</small></ng-container></td></tr></tbody></table></div>
        <ng-template #missing>Unavailable</ng-template>
      </section>
      <window-optimizer *ngIf="user && optimizerPage" [csrf]="csrf"></window-optimizer>
      <ticker-history
          *ngIf="user && historyPage"
          [stocks]="stocks"
      ></ticker-history>
      <ng-container *ngIf="user && !optimizerPage && !historyPage"
        ><div class="grid" [class.bot-grid]="robotPage">
          <section class="card" id="place-order" *ngIf="!robotPage">
            <div class="sectionhead">
              <div>
                <p class="eyebrow">MARKET</p>
                <h2>Place an order</h2>
              </div>
              <span class="tag">SERVER PRICED</span>
            </div>
            <p class="muted">
              Orders use the latest available EUR price. Prices are never set by
              the client.
            </p>
            <label
              >Stock<select [(ngModel)]="symbol" (change)="loadPrices()">
                <option value="" disabled>Select a stock</option>
                <option *ngFor="let stock of stocks" [value]="stock[0]">
                  {{ stock[0] }} · {{ stock[1] }}
                </option>
              </select></label
            >
            <div class="latest">
              Latest recorded price
              <strong>{{
                prices.length
                  ? (prices[0].price | currency: prices[0].currency)
                  : "Unavailable"
              }}</strong>
            </div>
            <label
              >Quantity (shares)<input
                type="number"
                min="0.000001"
                step="0.000001"
                [(ngModel)]="quantity"
            /></label>
            <div class="latest" *ngIf="prices.length && quantity > 0">
              Estimated total <strong [class.insufficient]="estimatedTotal > user.balance">{{ estimatedTotal | currency:'EUR' }}</strong>
            </div>
            <p class="insufficient small" *ngIf="prices.length && quantity > 0 && estimatedTotal > user.balance">Insufficient available credit to buy this quantity.</p>
            <div class="actions">
              <button class="primary" (click)="trade('BUY')">Buy stock</button
              ><button class="secondary" (click)="trade('SELL')">
                Sell stock
              </button>
            </div>
            <p class="muted small">
              USD prices are converted at a fixed rate of 1 EUR = 1.08 USD.
              Orders require a recent EUR price.
            </p>
          </section>
          <section class="card" *ngIf="robotPage">
            <div class="sectionhead">
              <div>
                <p class="eyebrow">AUTOMATION</p>
                <h2>Robot accounts</h2>
              </div>
              <span class="tag">{{ robots.length }} ACCOUNTS</span>
            </div>
            <p class="muted">
              Create API credentials with access suited to each robot.
            </p>
            <div *ngFor="let robot of robots" class="robot">
              <div>
                <strong>{{ robot.name }}</strong
                ><small
                  >{{ robot.can_write ? "Read & write" : "Read only" }} ·
                  {{ robot.balance | currency: "EUR" }}</small
                >
              </div>
              <button class="remove" (click)="remove(robot.id)">Remove</button>
            </div>
            <hr />
            <h2>Trading bots</h2>
            <p class="muted">Each bot follows one ticker, invests EUR 1 per purchase, and holds at most one position. Pausing stops purchases and sales. Settings changes apply to future purchases.</p>
            <button class="secondary" (click)="loadBots()">Refresh bots and results</button>
            <article *ngFor="let bot of bots" class="bot-editor">
              <h3>{{bot.name}} <span class="tag">{{bot.enabled ? 'RUNNING' : 'PAUSED'}}</span></h3>
              <p>Available credit: {{bot.balance | currency:'EUR'}} ? {{bot.can_write ? 'Trading allowed' : 'Read only: cannot run'}}</p>
              <div class="bot-settings">
                <label>Ticker<select [(ngModel)]="bot.symbol"><option *ngFor="let stock of stocks" [value]="stock[0]">{{stock[0]}}</option></select></label>
                <label>Increase window (minutes)<input type="number" min="1" max="10080" step="1" [(ngModel)]="bot.increase_minutes" /></label>
                <label>Minimum distinct prices<input type="number" min="2" max="100000" step="1" [(ngModel)]="bot.minimum_samples" /></label>
                <label>Minimum sale gain (%)<input type="number" min="0.0001" step="0.1" [(ngModel)]="bot.minimum_gain" /></label>
                <label>Trailing decrease (%)<input type="number" min="0.0001" max="99.99" step="0.1" [(ngModel)]="bot.trailing_decrease" /></label>
              </div>
              <label class="check"><input type="checkbox" [(ngModel)]="bot.enabled" [disabled]="!bot.can_write" /> Run bot</label>
              <p class="muted small">No declines allowed in the entry window. Sale requires the minimum gain still to hold and a pullback strictly greater than the trailing decrease. EUR prices use the existing fixed conversion rate.</p>
              <button class="primary" (click)="saveBot(bot)">Save settings</button>
              <p *ngIf="bot.error" class="insufficient" role="alert">{{bot.error}}</p>
              <div class="bot-metrics">
                <span>Purchases <strong>{{bot.purchases.length}}</strong></span>
                <span>Open <strong>{{openCount(bot)}}</strong></span>
                <span>Realized gain <strong>{{realizedGain(bot) | currency:'EUR':'symbol':'1.2-6'}}</strong></span>
                <span>Final gain* <strong>{{finalGain(bot) | currency:'EUR':'symbol':'1.2-6'}}</strong><small>{{bot.purchases.length ? finalGain(bot) / bot.purchases.length * 100 : 0 | number:'1.2-4'}}%</small></span>
              </div>
              <p class="muted small">*Open purchases count as -100% (EUR -1) until sold. Realized gain includes completed sales only; final result is final once every purchase is closed. Hotness is the entry-window price increase.</p>
              <div class="table-scroll"><table><thead><tr><th>Stock</th><th>Purchase</th><th>Sale</th><th>Entry / exit price</th><th>Cost / proceeds</th><th>Hotness</th><th>Gain</th><th>Result</th></tr></thead>
                <tbody><tr *ngFor="let purchase of bot.purchases">
                  <td>{{purchase.symbol}}</td><td>{{purchase.purchase_at | date:'dd/MM/yyyy HH:mm:ss'}}</td>
                  <td>{{purchase.sale_at ? (purchase.sale_at | date:'dd/MM/yyyy HH:mm:ss') : 'OPEN'}}</td>
                  <td>{{purchase.purchase_price | number:'1.2-6'}} / {{purchase.sale_price == null ? 'Pending' : (purchase.sale_price | number:'1.2-6')}}</td>
                  <td>{{purchase.cost | currency:'EUR'}} / {{purchase.proceeds == null ? 'Pending' : (purchase.proceeds | currency:'EUR':'symbol':'1.2-6')}}</td>
                  <td>{{purchase.hotness | number:'1.2-4'}}%</td><td>{{purchase.gain_percent | number:'1.2-4'}}%</td>
                  <td>{{purchase.result_eur | currency:'EUR':'symbol':'1.2-6'}}</td>
                </tr><tr *ngIf="!bot.purchases.length"><td colspan="8">No purchases yet. Enable the bot and wait for a qualifying upward window.</td></tr></tbody>
              </table></div>
            </article>
            <label
              >Account name<input
                [(ngModel)]="robotName"
                placeholder="e.g. Market watcher"
                maxlength="255" /></label
            ><label class="check"
              ><input type="checkbox" [(ngModel)]="canWrite" /> Allow
              trading</label
            ><button class="secondary full" (click)="createRobot()">
              + Create robot account
            </button>
            <div class="token" *ngIf="token">
              <strong>Save this token now</strong>
              <p>It will not be shown again.</p>
              <code>{{ token }}</code>
            </div>
          </section>
        </div></ng-container
      >
      <footer>
        STOCK trading <span>Built for thoughtful investing.</span>
      </footer>
    </main>`,
})
class App implements OnInit {
  constructor(private readonly changeDetector: ChangeDetectorRef) {}
  optimizerPage = new URLSearchParams(window.location.search).get("page") === "optimizer";
  robotPage = new URLSearchParams(window.location.search).get("page") === "robots";
  historyPage = new URLSearchParams(window.location.search).get("page") === "history";
  user: any = null;
  robots: any[] = [];
  bots: any[] = [];
  recap: any[] = [];
  holdings: Record<string, number> = {};
  get estimatedTotal(): number { return Math.round((Number(this.prices[0]?.price) * Number(this.quantity) + Number.EPSILON) * 100) / 100; }
  periods = ["hour", "day", "week", "month"];
  stockName(symbol: string): string { return this.stocks.find(stock => stock[0] === symbol)?.[1] ?? symbol; }
  change(current: number, previous: number): number { return (current / previous - 1) * 100; }
  prices: any[] = [];
  csrf = "";
  token = "";
  message = "";
  robotName = "";
  canWrite = false;
  symbol = "AAPL";
  quantity = 1;
  stocks = [
    ["AAPL", "Apple Inc"],
    ["NVDA", "NVIDIA Corporation"],
    ["SMDS", "DS Smith PLC Sponsored ADR"],
    ["ANT", "Anthropic, PBC Class A"],
    ["SNDK", "Sandisk Corporation"],
    ["SOFI", "SoFi Technologies Inc"],
    ["SPCX", "Space Exploration Technologies Corp. Class A"],
    ["T", "AT&T Inc"],
    ["AAL", "American Airlines Group Inc."],
    ["INTC", "Intel Corporation"],
    ["GRAB", "Grab Holdings Limited Class A"],
  ];
  async request(path: string, method = "GET", body?: unknown): Promise<any> {
    const response = await fetch(path, {
      method,
      headers: {
        ...(body ? { "Content-Type": "application/json" } : {}),
        ...(this.csrf ? { "X-CSRF-TOKEN": this.csrf } : {}),
      },
      body: body ? JSON.stringify(body) : undefined,
      redirect: "manual",
    });
    if (!response.ok) {
      const error = await response.json().catch(() => null);
      throw new Error(error?.message ||
        (response.status === 503
          ? "A recent EUR price is unavailable. Please try again later."
          : `Request failed (${response.status}).`),
      );
    }
    if (
      response.status === 204 ||
      response.headers.get("content-length") === "0"
    )
      return null;
    const text = await response.text();
    return text ? JSON.parse(text) : null;
  }
  async ngOnInit() {
    try {
      const c = await this.request("/api/csrf");
      this.csrf = c.token;
      this.user = await this.request("/api/me");
      this.changeDetector.detectChanges();
      if (this.optimizerPage || this.historyPage) return;
      await Promise.all([this.loadRobots().catch(() => { this.message = "Unable to load robot accounts."; }), this.loadPrices(), this.loadRecap(), this.loadHoldings()]);
      this.connectPrices();
    } catch {
      this.user = null;
    } finally { this.changeDetector.detectChanges(); }
  }
  async loadRecap() {
    try { const rows = await this.request("/api/prices/recap"); for (const row of rows) { const current = this.recap.find(item => item.symbol === row.symbol); if (current?.price_at && (!row.price_at || Date.parse(current.price_at) > Date.parse(row.price_at))) { row.price = current.price; row.price_at = current.price_at; } } this.recap = rows; } catch { this.message = "Unable to load market overview."; } finally { this.changeDetector.detectChanges(); }
  }
  connectPrices() {
    const stream = new EventSource('/api/prices/stream');
    stream.onopen = () => { void this.loadRecap(); void this.loadPrices(); };
    stream.addEventListener('price', (event: MessageEvent) => {
      const update = JSON.parse(event.data);
      const row = this.recap.find(item => item.symbol === update.symbol);
      if (row && (!row.price_at || Date.parse(update.observedAt) >= Date.parse(row.price_at))) {
        row.price = update.usd;
        row.price_at = update.observedAt;
      }
      if (this.symbol === update.symbol && (this.prices[0]?.symbol !== update.symbol || Date.parse(update.observedAt) >= Date.parse(this.prices[0].observed_at))) {
        this.prices = [{ symbol: update.symbol, price: update.eur, currency: 'EUR', observed_at: update.observedAt }];
      }
      this.changeDetector.detectChanges();
    });
  }
  async loadHoldings() {
    try { const rows = await this.request('/api/holdings'); this.holdings = Object.fromEntries(rows.map((row: any) => [row.symbol, Number(row.quantity)])); }
    catch { this.message = 'Unable to load your holdings.'; }
    finally { this.changeDetector.detectChanges(); }
  }
  async loadRobots() {
    this.robots = await this.request("/api/robots");
    if (this.robotPage) await this.loadBots();
    this.changeDetector.detectChanges();
  }
  openCount(bot: any): number { return bot.purchases.filter((p: any) => p.sale_price == null).length; }
  realizedGain(bot: any): number { return bot.purchases.filter((p: any) => p.sale_price != null).reduce((sum: number, p: any) => sum + Number(p.result_eur), 0); }
  finalGain(bot: any): number { return bot.purchases.reduce((sum: number, p: any) => sum + Number(p.result_eur), 0); }
  async loadBots() {
    try {
      const bots = await this.request('/api/bots');
      this.bots = await Promise.all(bots.map(async (bot: any) => ({...bot,
        symbol: bot.symbol || 'AAPL', enabled: !!bot.enabled,
        increase_minutes: bot.increase_minutes ?? 5, minimum_samples: bot.minimum_samples ?? 3,
        minimum_gain: bot.minimum_gain ?? 5, trailing_decrease: bot.trailing_decrease ?? 1,
        purchases: await this.request('/api/bots/' + bot.id + '/purchases')})));
    } catch (e) { this.message = (e as Error).message; }
    finally { this.changeDetector.detectChanges(); }
  }
  async saveBot(bot: any) {
    bot.error = '';
    try {
      const gain = Number(bot.minimum_gain), decrease = Number(bot.trailing_decrease);
      if (!Number.isInteger(Number(bot.increase_minutes)) || Number(bot.increase_minutes) < 1 || Number(bot.increase_minutes) > 10080
        || !Number.isInteger(Number(bot.minimum_samples)) || Number(bot.minimum_samples) < 2 || Number(bot.minimum_samples) > 100000
        || !(gain > 0 && gain <= 10000 && decrease > 0 && decrease < 100)
        || (1 + gain / 100) * (1 - decrease / 100) <= 1)
        throw new Error('Use whole minutes (1-10080), at least 2 distinct prices, and a trailing decrease small enough to preserve profit at the minimum gain.');
      await this.request('/api/bots/' + bot.id, 'PUT', {symbol: bot.symbol, enabled: bot.enabled, window: {
        purchaseThresholdMinimumIncreaseTime: Number(bot.increase_minutes),
        purchaseThresholdMinimumSamples: Number(bot.minimum_samples),
        saleMinimumIncreaseProcent: gain, saleMaximumDecreaseProcent: decrease}});
      this.message = 'Bot settings saved.';
    } catch (e) { bot.error = (e as Error).message; }
    finally { this.changeDetector.detectChanges(); }
  }
  async loadPrices() {
    const symbol = this.symbol;
    try {
      const prices = await this.request("/api/prices/" + symbol + "/history");
      if (this.symbol !== symbol) return;
      if (this.prices[0]?.symbol === symbol && (!prices[0] || Date.parse(this.prices[0].observed_at) > Date.parse(prices[0].observed_at))) return;
      this.prices = prices;
    } catch {
      if (this.symbol === symbol) this.prices = [];
    } finally { this.changeDetector.detectChanges(); }
  }
  async selectStock(symbol: string) {
    this.symbol = symbol;
    this.quantity = 0;
    this.prices = [];
    document.getElementById('place-order')?.scrollIntoView({ behavior: 'smooth', block: 'start' });
    try {
      const prices = await this.request('/api/prices/' + symbol + '/history');
      if (this.symbol !== symbol) return;
      if (!this.prices[0] || (prices[0] && Date.parse(prices[0].observed_at) >= Date.parse(this.prices[0].observed_at))) this.prices = prices;
      const price = Number(this.prices[0]?.price);
      if (price > 0) {
        // The server rounds the order total to cents; stay below the half-cent boundary.
        this.quantity = Math.max(0, Math.ceil(((Number(this.user.balance) + 0.005) / price) * 1_000_000 - 1e-7) - 1) / 1_000_000;
      }
    } catch {
      if (this.symbol === symbol) this.prices = [];
    } finally { this.changeDetector.detectChanges(); }
  }
  async trade(side: string) {
    try {
      await this.request("/api/trades", "POST", {
        symbol: this.symbol,
        side,
        quantity: this.quantity,
      });
      this.user = await this.request("/api/me");
      await this.loadHoldings();
      this.symbol = "";
      this.quantity = 0;
      this.prices = [];
      this.message = "Order completed.";
      window.scrollTo({ top: 0, behavior: "smooth" });
    } catch (e) {
      this.message = (e as Error).message;
    } finally { this.changeDetector.detectChanges(); }
  }
  async createRobot() {
    try {
      const result = await this.request("/api/robots", "POST", {
        name: this.robotName,
        canWrite: this.canWrite,
      });
      this.token = result.token;
      this.robotName = "";
      await this.loadRobots();
      this.message = "Robot account created.";
    } catch (e) {
      this.message = (e as Error).message;
    } finally { this.changeDetector.detectChanges(); }
  }
  async remove(id: number) {
    if (!confirm("Remove this robot account?")) return;
    try {
      await this.request("/api/robots/" + id, "DELETE");
      await this.loadRobots();
      this.message = "Robot account removed.";
    } catch (e) {
      this.message = (e as Error).message;
    } finally { this.changeDetector.detectChanges(); }
  }
}
bootstrapApplication(App, {
  providers: [provideHttpClient()]
}).catch(console.error);

