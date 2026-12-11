import { Component } from "@angular/core";

@Component({
    selector: "ticker-history",
    standalone: true,
    template: `
    <section class="card">
      <p class="eyebrow">MARKET HISTORY</p>
      <h1>Ticker history</h1>
      <p class="muted">
        Explore recorded prices over an hour, day, week, or month.
      </p>
    </section>
  `,
})
export class History {}