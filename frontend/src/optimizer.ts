import { Component, Input, OnInit, OnDestroy, ChangeDetectorRef } from "@angular/core";
import { CommonModule } from "@angular/common";
import { FormsModule } from "@angular/forms";

interface Run { executionId: number; status: string; createdAt?: string; }
interface Progress { phase: string; ticker: string; completed: number; total: number; ticker_count: number; observation_count: number; updated_at: string; }
interface Status extends Run { exitCode: string; progress: Progress[]; history: { snapshot_at: string; ticker_count: number; observation_count: number }[]; }
interface Summary { ticker: string; positive_combinations: number; best_final_gain_eur: number | null; }
interface Result {
  ticker: string; matching_tickers: number; result_count: number;
  increase_minutes: number; minimum_samples: number; minimum_gain: number; trailing_decrease: number;
  purchases: number; sales: number; open_purchases: number; realized_gain_eur: number;
  final_gain_eur: number; gain_percent: number; average_hotness_percent: number;
}

@Component({
  selector: "window-optimizer",
  standalone: true,
  imports: [CommonModule, FormsModule],
  template: `
    <section class="card optimizer">
      <div class="sectionhead"><div><p class="eyebrow">HISTORICAL ANALYSIS</p><h1>Window optimizer</h1></div><span class="tag">SIMULATION</span></div>
      <p>Find profitable trading windows across the full EUR price history. Each simulated purchase invests EUR 1, with one open position per ticker and window. No actual trades are placed.</p>
      <p class="muted small">37,680 valid combinations: 1-30 minutes; minimum samples = minutes + 3; sale gain 1-15% in 0.5% steps; trailing decrease 0.1-5% in 0.1% steps. Unsafe combinations are excluded.</p>
      <div class="actions"><button class="primary" (click)="start()" [disabled]="starting || loadingRuns || running">{{starting ? 'Starting...' : 'Run optimizer'}}</button><button class="secondary" (click)="refreshRuns()" [disabled]="loadingRuns || starting">Refresh runs</button></div>
      <p *ngIf="error" class="insufficient" role="alert">{{error}}</p>
      <p *ngIf="loadingRuns" role="status">Loading recent runs...</p>
      <label *ngIf="runs.length">Recent run<select [ngModel]="selectedId" (ngModelChange)="selectRun($event)" [disabled]="starting"><option *ngFor="let run of runs" [ngValue]="run.executionId">#{{run.executionId}} - {{run.status}}{{run.createdAt ? ' - ' + (run.createdAt | date:'dd/MM/yyyy HH:mm:ss') : ''}}</option></select></label>
      <p *ngIf="!loadingRuns && !runs.length && !error" class="muted">No optimization runs yet. Run the optimizer to compare historical trading windows.</p>
      <section *ngIf="selectedId" class="optimizer-progress" aria-label="Optimization progress">
        <div class="sectionhead"><strong>Run #{{selectedId}}: {{status?.status || 'Loading'}}</strong><button class="link" (click)="retry()" [disabled]="polling">Refresh status</button></div>
        <div aria-live="polite">
          <progress max="100" [attr.value]="status?.status === 'COMPLETED' || progress?.total ? percent : null" aria-label="Optimization completion"></progress>
          <p>{{phaseLabel}}<span *ngIf="progress?.total"> - {{percent}}% ({{progress!.completed | number}} / {{progress!.total | number}} evaluations)</span></p>
          <p *ngIf="progress?.ticker && progress?.phase === 'REPLAYING'">Current ticker: <strong>{{progress!.ticker}}</strong></p>
        </div>
        <p *ngIf="progress?.observation_count || status?.history?.length" class="muted small">{{progress?.observation_count || status?.history?.[0]?.observation_count | number}} observations across {{progress?.ticker_count || status?.history?.[0]?.ticker_count | number}} tickers.</p>
        <p *ngIf="status?.status === 'FAILED' || status?.status === 'ABANDONED' || status?.status === 'STOPPED'" class="insufficient" role="alert">This run did not complete. Its results are unavailable. You can start a new run.</p>
      </section>
    </section>
    <section *ngIf="status?.status === 'COMPLETED'" class="card optimizer-results">
      <p class="eyebrow">POSITIVE RESULTS</p><h2>Profitable parameter combinations</h2>
      <p class="muted">Final gain includes EUR -1 for each unsold purchase. Combined results include all tickers, including those that lost money. Hotness is the average entry-window increase.</p>
      <p *ngIf="status?.history?.[0]?.snapshot_at" class="muted small">History snapshot: {{status!.history[0].snapshot_at | date:'dd/MM/yyyy HH:mm:ss'}}</p>
      <div class="optimizer-summaries" *ngIf="summaries.length">
        <button *ngFor="let summary of summaries" class="secondary" [class.selected]="selectedTickers.includes(summary.ticker)" [attr.aria-pressed]="selectedTickers.includes(summary.ticker)" (click)="toggleTicker(summary.ticker)" [disabled]="loadingResults">
          <strong>{{summary.ticker === '*' ? 'All tickers' : summary.ticker}}</strong><span>{{summary.positive_combinations | number}} positive combinations</span><small>{{summary.best_final_gain_eur == null ? 'No positive gain' : 'Best gain: ' + (summary.best_final_gain_eur | currency:'EUR':'symbol':'1.2-6')}}</small>
        </button>
      </div>
      <div class="optimizer-comparison">
        <p>Select multiple ticker cards to compare their positive results. The combined summary is a separate view.</p>
        <label>Order by<select [(ngModel)]="sort" (ngModelChange)="changeOrder()" [disabled]="loadingResults"><option value="final_gain_eur">Final gain</option><option value="sales">Amount of sales</option><option value="gain_percent">Gain / invested</option><option value="parameters">Parameter combination (group tickers)</option></select></label>
        <label *ngIf="sort !== 'parameters'">Direction<select [(ngModel)]="direction" (ngModelChange)="changeOrder()" [disabled]="loadingResults"><option value="desc">Highest first</option><option value="asc">Lowest first</option></select></label>
        <label class="check" *ngIf="selectedTickers.length > 1"><input type="checkbox" [(ngModel)]="sharedOnly" (ngModelChange)="changeOrder()" [disabled]="loadingResults" /> Only settings profitable for every selected ticker</label>
      </div>
      <div class="sectionhead"><h3>{{selectionLabel}}</h3><span>{{total | number}} positive combinations</span></div>
      <p *ngIf="loadingResults" role="status">Loading results...</p>
      <p *ngIf="resultsError" class="insufficient" role="alert">{{resultsError}} <button class="link" (click)="loadCompleted()">Retry results</button></p>
      <p *ngIf="!loadingResults && !resultsError && !total" class="muted">No parameter combination produced a positive final gain for this selection.</p>
      <div class="table-scroll" *ngIf="results.length" [attr.aria-busy]="loadingResults"><table>
        <caption>{{selectionLabel}}: {{sortLabel}}</caption>
        <thead><tr><th>Ticker</th><th>Profitable tickers</th><th>Window (min)</th><th>Min. samples</th><th>Min. sale gain</th><th>Trailing decrease</th><th>Purchases</th><th>Sales</th><th>Open</th><th>Avg. hotness</th><th>Realized gain</th><th>Final gain</th><th>Gain / invested</th></tr></thead>
        <tbody><tr *ngFor="let row of results"><td><strong>{{row.ticker === '*' ? 'Combined' : row.ticker}}</strong></td><td>{{row.ticker === '*' ? 'Combined' : row.matching_tickers + ' / ' + selectedTickers.length}}</td><td>{{row.increase_minutes}}</td><td>{{row.minimum_samples}}</td><td>{{row.minimum_gain | number:'1.1-1'}}%</td><td>{{row.trailing_decrease | number:'1.1-1'}}%</td><td>{{row.purchases | number}}</td><td>{{row.sales | number}}</td><td>{{row.open_purchases | number}}</td><td>{{row.average_hotness_percent | number:'1.2-4'}}%</td><td>{{row.realized_gain_eur | currency:'EUR':'symbol':'1.2-6'}}</td><td class="positive">{{row.final_gain_eur | currency:'EUR':'symbol':'1.2-6'}}</td><td>{{row.gain_percent | number:'1.2-4'}}%</td></tr></tbody>
      </table></div>
      <div class="actions optimizer-pagination" *ngIf="total"><button class="secondary" (click)="page(-1)" [disabled]="loadingResults || offset === 0">Previous</button><span>{{offset + 1}}-{{Math.min(offset + pageSize, total)}} of {{total | number}}</span><button class="secondary" (click)="page(1)" [disabled]="loadingResults || offset + pageSize >= total">Next</button></div>
    </section>
  `,
})
export class Optimizer implements OnInit, OnDestroy {
  @Input() csrf = "";
  readonly Math = Math;
  readonly pageSize = 50;
  runs: Run[] = [];
  selectedId: number | null = null;
  status: Status | null = null;
  summaries: Summary[] = [];
  results: Result[] = [];
  ticker = "*";
  selectedTickers = ["*"];
  sort = "final_gain_eur";
  direction = "desc";
  sharedOnly = false;
  private matchedTotal: number | null = null;
  get selectionLabel(): string { return this.selectedTickers[0] === '*' ? 'Across all tickers' : this.selectedTickers.join(', '); }
  get sortLabel(): string { return this.sort === 'parameters' ? 'Grouped by parameter combination' : ({sales:'Amount of sales',gain_percent:'Gain / invested',final_gain_eur:'Final gain'} as Record<string,string>)[this.sort] + (this.direction === 'desc' ? ' (highest first)' : ' (lowest first)'); }
  offset = 0;
  starting = false;
  loadingRuns = false;
  loadingResults = false;
  polling = false;
  error = "";
  resultsError = "";
  private timer?: ReturnType<typeof setTimeout>;
  private selection = 0;
  private resultRequest = 0;
  private destroyed = false;
  private controller = new AbortController();
  constructor(private readonly detector: ChangeDetectorRef) {}
  get progress(): Progress | undefined { return this.status?.progress?.[0]; }
  get total(): number { return this.matchedTotal ?? this.summaries.filter(row => this.selectedTickers.includes(row.ticker)).reduce((sum,row) => sum + Number(row.positive_combinations),0); }
  get running(): boolean { return this.runs.some(run => this.active(run.status)); }
  get percent(): number {
    if (this.status?.status === 'COMPLETED') return 100;
    return this.progress?.total ? Math.min(99, Math.floor(this.progress.completed / this.progress.total * 100)) : 0;
  }
  get phaseLabel(): string {
    if (this.status?.status === 'COMPLETED') return 'Optimization completed';
    if (this.status && !this.active(this.status.status)) return 'Optimization ended';
    return ({READING: 'Reading historical prices', REPLAYING: 'Evaluating trading windows', AGGREGATING: 'Combining all tickers', SAVING: 'Saving summaries'} as Record<string,string>)[this.progress?.phase ?? ''] ?? 'Waiting for the job to start';
  }
  private active(status: string): boolean { return ['STARTING','STARTED','STOPPING','UNKNOWN'].includes(status); }
  private render(): void { if (!this.destroyed) this.detector.detectChanges(); }
  private async request<T>(path: string, method = 'GET'): Promise<T> {
    const response = await fetch('/api/window-optimizer' + path, {method, headers: {'X-CSRF-TOKEN': this.csrf}, redirect: 'manual', signal: this.controller.signal});
    if (!response.ok) {
      const body = await response.json().catch(() => null);
      throw new Error(body?.message || (response.status === 401 || response.status === 403 || response.type === 'opaqueredirect' ? 'Your session expired. Sign in again.' : `Optimizer request failed (${response.status}). Please retry.`));
    }
    return response.json();
  }
  async ngOnInit(): Promise<void> { await this.refreshRuns(); }
  ngOnDestroy(): void { this.destroyed = true; clearTimeout(this.timer); this.controller.abort(); }
  async refreshRuns(): Promise<void> {
    this.loadingRuns = true;
    this.error = '';
    try {
      this.runs = await this.request<Run[]>('');
      if (!this.selectedId && this.runs.length) {
        const saved = Number(new URLSearchParams(location.search).get('run'));
        await this.selectRun(this.runs.some(run => run.executionId === saved) ? saved : this.runs[0].executionId);
      }
    } catch (e) { if (!this.destroyed) this.error = (e as Error).message; }
    finally { this.loadingRuns = false; this.render(); }
  }
  async start(): Promise<void> {
    if (this.starting || this.running) return;
    this.starting = true;
    this.error = '';
    try {
      const run = await this.request<Run>('', 'POST');
      this.runs = [run,...this.runs.filter(item => item.executionId !== run.executionId)];
      await this.selectRun(run.executionId);
    } catch (e) { if (!this.destroyed) this.error = (e as Error).message + ' Refresh runs before trying to start again.'; }
    finally { this.starting = false; this.render(); }
  }
  async selectRun(id: number): Promise<void> {
    clearTimeout(this.timer);
    this.selection++;
    this.resultRequest++;
    this.selectedId = id;
    this.status = null;
    this.summaries = [];
    this.results = [];
    this.ticker = '*';
    this.selectedTickers = ['*'];
    this.sharedOnly = false;
    this.matchedTotal = null;
    this.offset = 0;
    this.error = this.resultsError = '';
    const url = new URL(location.href);
    url.searchParams.set('run', String(id));
    history.replaceState(null, '', url);
    await this.poll(this.selection);
  }
  async retry(): Promise<void> { clearTimeout(this.timer); await this.poll(this.selection); }
  private async poll(selection: number): Promise<void> {
    const id = this.selectedId;
    if (!id || this.destroyed) return;
    this.polling = true;
    this.render();
    try {
      const status = await this.request<Status>('/' + id);
      if (selection !== this.selection || this.destroyed) return;
      this.status = status;
      this.error = '';
      this.runs = this.runs.map(run => run.executionId === id ? {...run,status:status.status} : run);
      if (status.status === 'COMPLETED') await this.loadCompleted();
      else if (this.active(status.status)) this.timer = setTimeout(() => { void this.poll(selection); }, 2000);
    } catch (e) { if (selection === this.selection && !this.destroyed) this.error = (e as Error).message + ' Use Refresh status to reconnect.'; }
    finally { if (selection === this.selection) this.polling = false; this.render(); }
  }
  async loadCompleted(): Promise<void> {
    const selection = this.selection, id = this.selectedId;
    this.loadingResults = true;
    this.resultsError = '';
    try {
      const summaries = await this.request<Summary[]>('/' + id + '/tickers');
      if (selection !== this.selection || this.destroyed) return;
      this.summaries = summaries;
      await this.loadResults();
    } catch (e) { if (selection === this.selection && !this.destroyed) this.resultsError = (e as Error).message; }
    finally { if (selection === this.selection) this.loadingResults = false; this.render(); }
  }
  async selectTicker(ticker: string): Promise<void> { this.ticker = ticker; this.selectedTickers = [ticker]; this.sharedOnly = false; await this.changeOrder(); }
  async toggleTicker(ticker: string): Promise<void> {
    if (ticker === '*') return this.selectTicker('*');
    const selected = this.selectedTickers.filter(value => value !== '*');
    this.selectedTickers = selected.includes(ticker) ? selected.filter(value => value !== ticker) : [...selected,ticker];
    if (!this.selectedTickers.length) this.selectedTickers = ['*'];
    this.ticker = this.selectedTickers[0];
    if (this.selectedTickers.length < 2) this.sharedOnly = false;
    await this.changeOrder();
  }
  async changeOrder(): Promise<void> { this.offset = 0; this.matchedTotal = null; await this.loadResults(); }
  async page(direction: number): Promise<void> {
    const offset = this.offset + direction * this.pageSize;
    if (offset < 0 || offset >= this.total || this.loadingResults) return;
    this.offset = offset;
    await this.loadResults();
  }
  private async loadResults(): Promise<void> {
    const request = ++this.resultRequest;
    this.loadingResults = true;
    this.resultsError = '';
    this.results = [];
    this.render();
    try {
      const query = new URLSearchParams({limit:String(this.pageSize),offset:String(this.offset),sort:this.sort,direction:this.direction,sharedOnly:String(this.sharedOnly)});
      this.selectedTickers.forEach(ticker => query.append('ticker',ticker));
      const rows = await this.request<Result[]>('/' + this.selectedId + '/results?' + query);
      if (request === this.resultRequest && !this.destroyed) { this.results = rows; this.matchedTotal = rows.length ? Number(rows[0].result_count ?? this.total) : 0; }
    } catch (e) { if (request === this.resultRequest && !this.destroyed) this.resultsError = (e as Error).message; }
    finally { if (request === this.resultRequest) this.loadingResults = false; this.render(); }
  }
}
