import { Component } from '@angular/core';
import { RouterLink } from '@angular/router';

@Component({
  selector: 'app-dashboard-page',
  standalone: true,
  imports: [RouterLink],
  templateUrl: './dashboard-page.component.html',
  styleUrl: './dashboard-page.component.scss'
})
export class DashboardPageComponent {
  readonly metricCards = [
    { label: 'Tổng số giao dịch', hint: 'Toàn bộ giao dịch đã xử lý' },
    { label: 'Giao dịch gian lận', hint: 'Kết quả đã được xác nhận' },
    { label: 'Giao dịch đáng ngờ', hint: 'Đang chờ rà soát' },
    { label: 'Giao dịch an toàn', hint: 'Giao dịch hợp lệ' }
  ];
}
