export function formatNumber(value: number | null | undefined, digits = 2): string {
  if (value === null || value === undefined || !Number.isFinite(value)) {
    return '—';
  }
  return new Intl.NumberFormat('vi-VN', {
    minimumFractionDigits: digits,
    maximumFractionDigits: digits
  }).format(value);
}

export function formatInteger(value: number | null | undefined): string {
  if (value === null || value === undefined || !Number.isFinite(value)) {
    return '—';
  }
  return new Intl.NumberFormat('vi-VN').format(value);
}

export function formatPercent(ratio: number | null | undefined, digits = 2): string {
  if (ratio === null || ratio === undefined || !Number.isFinite(ratio)) {
    return '—';
  }
  return `${formatNumber(ratio * 100, digits)}%`;
}

export function formatDateTime(value: string | null | undefined): string {
  if (!value) {
    return '—';
  }
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) {
    return value;
  }
  return new Intl.DateTimeFormat('vi-VN', {
    dateStyle: 'short',
    timeStyle: 'medium'
  }).format(date);
}

export function riskLabel(riskLevel: string | null | undefined): string {
  switch (riskLevel) {
    case 'CAO':
      return 'Rủi ro cao';
    case 'TRUNG_BINH':
      return 'Nghi ngờ';
    case 'THAP':
      return 'An toàn';
    default:
      return 'Chưa đánh giá';
  }
}

export function riskBadgeClass(riskLevel: string | null | undefined): string {
  switch (riskLevel) {
    case 'CAO':
      return 'badge-danger';
    case 'TRUNG_BINH':
      return 'badge-warning';
    case 'THAP':
      return 'badge-success';
    default:
      return 'badge-neutral';
  }
}

export function txnStatusLabel(status: string | null | undefined): string {
  switch (status) {
    case 'DA_CHAM':
      return 'Đã chấm điểm';
    case 'CHO_CHAM':
      return 'Chờ chấm điểm';
    case 'LOI_CHAM':
      return 'Lỗi chấm điểm';
    default:
      return status || '—';
  }
}

export function txnStatusBadgeClass(status: string | null | undefined): string {
  switch (status) {
    case 'DA_CHAM':
      return 'badge-success';
    case 'CHO_CHAM':
      return 'badge-info';
    case 'LOI_CHAM':
      return 'badge-danger';
    default:
      return 'badge-neutral';
  }
}

export function alertStatusLabel(status: string | null | undefined): string {
  switch (status) {
    case 'MOI':
      return 'Chưa xử lý';
    case 'DANG_XEM':
      return 'Đang xử lý';
    case 'DA_DONG':
      return 'Đã xử lý';
    default:
      return status || '—';
  }
}

export function alertStatusBadgeClass(status: string | null | undefined): string {
  switch (status) {
    case 'MOI':
      return 'badge-danger';
    case 'DANG_XEM':
      return 'badge-warning';
    case 'DA_DONG':
      return 'badge-success';
    default:
      return 'badge-neutral';
  }
}

export function verdictLabel(verdict: string | null | undefined): string {
  switch (verdict) {
    case 'GIAN_LAN':
      return 'Xác nhận gian lận';
    case 'BINH_THUONG':
      return 'Giao dịch bình thường';
    case 'CAN_XEM_THEM':
      return 'Cần xem thêm';
    default:
      return verdict || '—';
  }
}

export function predictionLabel(prediction: string | null | undefined): string {
  switch (prediction) {
    case 'FRAUD':
      return 'Gian lận (FRAUD)';
    case 'NORMAL':
      return 'Bình thường (NORMAL)';
    default:
      return 'Chưa có kết luận';
  }
}
