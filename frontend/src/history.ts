import { CommonModule } from "@angular/common";
import { ChangeDetectorRef, Component, OnInit } from "@angular/core";

interface Observation {
    price: number;
    currency: string;
    observed_at: string;
}
@Component({
    selector: "ticker-history",
    standalone: true,
    imports: [CommonModule],
    template: `
    <section class="card">
      <p class="eyebrow">MARKET HISTORY</p>
      <h1>Ticker history</h1>
        <p class="muted">AAPL · Daily history · USD</p>
        <p *ngIf="loading" role="status">Loading history...</p>
        <p *ngIf="error" class="insufficient" role="alert">{{ error }}</p>
        <p *ngIf="!loading && !error">
            {{ observations.length }} recorded observations.
        </p>
    </section>
  `,
})
export class History implements OnInit {
    observations: Observation[] = [];
    loading = false;
    error = "";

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
                "/api/ticker-history?symbol=AAPL&range=day"
            );
            if (!response.ok) throw new Error("History request failed");
            this.observations = await response.json();
        } catch {
            this.error = "Unable to load ticker history.";
        } finally {
            this.loading = false;
            this.changeDetector.detectChanges();
        }
    }
}