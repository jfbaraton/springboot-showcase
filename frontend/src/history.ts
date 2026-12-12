import { CommonModule } from "@angular/common";
import { ChangeDetectorRef, Component, OnInit, Input } from "@angular/core";
import { FormsModule } from "@angular/forms";
import {
    BaseChartDirective, provideCharts, withDefaultRegisterables
} from "ng2-charts";
import { ChartData, ChartOptions } from "chart.js";

interface Observation {
    price: number;
    currency: string;
    observed_at: string;
}
@Component({
    selector: "ticker-history",
    standalone: true,
    imports: [CommonModule, FormsModule, BaseChartDirective],
    providers: [provideCharts(withDefaultRegisterables())],
    template: `
    <section class="card">
      <p class="eyebrow">MARKET HISTORY</p>
      <h1>Ticker history</h1>
        <label>Ticker<select 
                [(ngModel)]="symbol"
                (ngModelChange)="load()"
                [disabled]="loading">
            <option  *ngFor="let stock of stocks" [value]="stock[0]">
                {{ stock[0] }} - {{ stock[1] }}
            </option>
        </select></label>
        <label>Range<select 
                [(ngModel)]="range"
                (ngModelChange)="load()"
                [disabled]="loading">
            <option  *ngFor="let oneRange of availableRanges" [value]="oneRange">
                {{ oneRange }}
            </option>
        </select></label>
        <p class="muted">{{ symbol }} · {{ range }} history · USD</p>
        <p *ngIf="loading" role="status">Loading history...</p>
        <p *ngIf="error" class="insufficient" role="alert">{{ error }}</p>
        <p *ngIf="!loading && !error && observations.length">
            {{ observations.length }} recorded observations.

            {{ observations[0].observed_at | date:'medium' }}
            –
            {{ observations[observations.length - 1].observed_at | date:'medium' }}
        </p>
        <p *ngIf="!loading && !error && !observations.length">
            no recorded observations.
        </p>
        <div *ngIf="!loading && !error && observations.length"
             style="position: relative; height: 360px">
            <canvas baseChart
                    [type]="'line'"
                    [data]="chartData"
                    [options]="chartOptions"
                    role="img"
                    [attr.aria-label]="symbol + ' price history in USD'">
            </canvas>
        </div>
    </section>
  `,
})
export class History implements OnInit {
    @Input() stocks: string[][] = [];
    observations: Observation[] = [];
    loading = false;
    error = "";
    symbol:string = "AAPL";
    range:string = "day";
    availableRanges:string[] = ["hour","day","week","month"];
    chartData: ChartData<"line"> = { datasets: [] };

    chartOptions: ChartOptions<"line"> = {
        responsive: true,
        maintainAspectRatio: false,
        animation: false,
        parsing: false,
        plugins: {
            legend: { display: false },
            tooltip: {
                callbacks: {
                    title: items => {
                        const timestamp = items[0]?.parsed.x;
                        return timestamp == null
                            ? ""
                            : new Date(timestamp).toLocaleString();
                    }
                }
            }
        },
        scales: {
            x: {
                type: "linear",
                ticks: {
                    maxTicksLimit: 6,
                    callback: value => new Date(Number(value)).toLocaleString()
                }
            },
            y: { title: { display: true, text: "Price (USD)" } }
        }
    };

    constructor(private readonly changeDetector: ChangeDetectorRef) {}

    ngOnInit() {
        void this.load();
    }

    async load() {
        this.loading = true;
        this.error = "";
        this.observations = [];
        try {
            const response = await fetch(
                `/api/ticker-history?symbol=${this.symbol}&range=${this.range}`
            );
            if (!response.ok) throw new Error("History request failed");
            this.observations = await response.json();
            this.chartData = {
                datasets: [{
                    label: `${this.symbol} (USD)`,
                    data: this.observations.map(row => ({
                        x: Date.parse(row.observed_at),
                        y: Number(row.price)
                    })),
                    borderColor: "#16a085",
                    backgroundColor: "#16a085",
                    borderWidth: 2,
                    pointRadius: 2,
                    pointHoverRadius: 5,
                    cubicInterpolationMode: "monotone"
                }]
            };
        } catch {
            this.error = "Unable to load ticker history.";
        } finally {
            this.loading = false;
            this.changeDetector.detectChanges();
        }
    }
}