package app.bpartners.api.model.mapper;

import static app.bpartners.api.model.Money.fromMajor;

import app.bpartners.api.model.Transaction;
import app.bpartners.api.model.TransactionCategory;
import app.bpartners.api.model.TransactionSupportingDocs;
import app.bpartners.api.repository.jpa.model.HInvoice;
import app.bpartners.api.repository.jpa.model.HTransaction;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@AllArgsConstructor
public class TransactionMapper {
  private final InvoiceMapper invoiceMapper;

  public HTransaction toEntity(Transaction domain, HInvoice invoiceEntity) {

    return HTransaction.builder()
        .id(domain.getId())
        .idAccount(domain.getIdAccount())
        .amount(String.valueOf(domain.getAmount().getValue()))
        .paymentDateTime(domain.getPaymentDatetime())
        .side(domain.getSide())
        .status(domain.getStatus())
        .currency(domain.getCurrency())
        .label(domain.getLabel())
        .enableStatus(domain.getEnableStatus())
        .invoice(invoiceEntity)
        .build();
  }

  public Transaction toDomain(
      HTransaction entity,
      TransactionCategory category,
      List<TransactionSupportingDocs> supportingDocs) {
    return Transaction.builder()
        .id(entity.getId())
        .idAccount(entity.getIdAccount())
        .invoiceDetails(invoiceMapper.toTransactionInvoice(entity.getInvoice()))
        .amount(fromMajor(entity.getAmount()))
        .currency(entity.getCurrency())
        .label(entity.getLabel())
        .reference(entity.getReference())
        .paymentDatetime(entity.getPaymentDateTime())
        .side(entity.getSide())
        .status(entity.getStatus())
        .category(category)
        .enableStatus(entity.getEnableStatus())
        .supportingDocuments(supportingDocs)
        .build();
  }
}
