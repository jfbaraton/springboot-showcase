import "zone.js";
import { bootstrapApplication } from "@angular/platform-browser";
import { Component, OnInit, ChangeDetectorRef } from "@angular/core";
import { CommonModule } from "@angular/common";
import { FormsModule } from "@angular/forms";

@Component({
  selector: "app-root",
  standalone: true,
  imports: [CommonModule, FormsModule],
  template: ` <header>
      <div class="wrap">
        <span class="brand">PORTFOLIO <small> / SHOWCASE</small></span
        ><a href="/oauth2/authorization/google" *ngIf="!user"
          >Sign in with Google →</a
        >
        <div *ngIf="user" class="account-menu"><a [href]="robotPage ? '/' : '/?page=robots'">{{ robotPage ? "Portfolio" : "Robot accounts" }}</a><div class="account-identity"><span>Signed in as</span><strong>{{ user.name || user.email }}</strong></div><form ngNoForm method="post" action="/logout">
          <input type="hidden" name="_csrf" [value]="csrf" /><button
            class="link"
          >
            Log out
          </button>
        </form></div>
      </div>
    </header>
    <main>
      <div class="intro" *ngIf="!robotPage">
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
      <section class="card recap" *ngIf="user && !robotPage">
        <p class="eyebrow">MARKET OVERVIEW</p><h2>Stock performance</h2>
        <p class="muted">Changes compare the latest USD price with the last available price at or before each lookback. Dates show the actual observations; older prices are included. A change is unavailable until a price has been recorded at or before its lookback.</p>
        <div class="table-scroll"><table><thead><tr><th>Stock</th><th>Latest USD</th><th>1 hour</th><th>1 day</th><th>1 week</th><th>1 month</th></tr></thead>
          <tbody><tr *ngFor="let row of recap"><td><strong>{{row.symbol}}</strong><small>{{stockName(row.symbol)}}</small></td><td><ng-container *ngIf="row.price !== null; else missing">{{row.price | currency:'USD'}}<small>{{row.price_at | date:'dd/MM/yyyy HH:mm'}}</small></ng-container></td>
            <td *ngFor="let period of periods"><ng-container *ngIf="row.price !== null && row[period + '_price'] !== null; else missing"><span [class.positive]="change(row.price,row[period + '_price']) >= 0" [class.negative]="change(row.price,row[period + '_price']) < 0">{{change(row.price,row[period + '_price']) >= 0 ? '+' : ''}}{{change(row.price,row[period + '_price']) | number:'1.2-2'}}%</span><small>{{row[period + '_at'] | date:'dd/MM/yyyy HH:mm'}}</small></ng-container></td></tr></tbody></table></div>
        <ng-template #missing>Unavailable</ng-template>
      </section>
      <ng-container *ngIf="user"
        ><div class="grid">
          <section class="card" *ngIf="!robotPage">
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
              >Quantity<input
                type="number"
                min="0.000001"
                step="0.000001"
                [(ngModel)]="quantity"
            /></label>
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
        PORTFOLIO SHOWCASE <span>Built for thoughtful investing.</span>
      </footer>
    </main>`,
})
class App implements OnInit {
  constructor(private readonly changeDetector: ChangeDetectorRef) {}
  robotPage = new URLSearchParams(window.location.search).get("page") === "robots";
  user: any = null;
  robots: any[] = [];
  recap: any[] = [];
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
    if (!response.ok)
      throw new Error(
        response.status === 503
          ? "A recent EUR price is unavailable. Please try again later."
          : `Request failed (${response.status}).`,
      );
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
      await Promise.all([this.loadRobots().catch(() => { this.message = "Unable to load robot accounts."; }), this.loadPrices(), this.loadRecap()]);
    } catch {
      this.user = null;
    } finally { this.changeDetector.detectChanges(); }
  }
  async loadRecap() {
    try { this.recap = await this.request("/api/prices/recap"); } catch { this.message = "Unable to load market overview."; } finally { this.changeDetector.detectChanges(); }
  }
  async loadRobots() {
    this.robots = await this.request("/api/robots");
    this.changeDetector.detectChanges();
  }
  async loadPrices() {
    try {
      this.prices = await this.request(
        "/api/prices/" + this.symbol + "/history",
      );
    } catch {
      this.prices = [];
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
      this.message = "Order completed.";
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
bootstrapApplication(App).catch(console.error);

