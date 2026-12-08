package app.bpartners.api.endpoint.rest.mapper;

import static app.bpartners.api.endpoint.rest.model.InvoiceStatus.PROPOSAL;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import app.bpartners.api.endpoint.rest.model.CreateProduct;
import app.bpartners.api.endpoint.rest.model.CrupdateInvoice;
import app.bpartners.api.endpoint.rest.validator.ArchiveInvoiceValidator;
import app.bpartners.api.endpoint.rest.validator.CreateProductValidator;
import app.bpartners.api.endpoint.rest.validator.CrupdateInvoiceValidator;
import app.bpartners.api.endpoint.rest.validator.PaymentRegValidator;
import java.util.List;
import org.junit.jupiter.api.Test;

class InvoiceRestMapperCreditNoteTest {
  private final CreateProductValidator productValidator = new CreateProductValidator();
  private final InvoiceRestMapper mapper =
      new InvoiceRestMapper(
          mock(CustomerRestMapper.class),
          new ProductRestMapper(productValidator),
          new CrupdateInvoiceValidator(mock(PaymentRegValidator.class), productValidator),
          mock(ArchiveInvoiceValidator.class));

  private CrupdateInvoice invoice(Boolean creditNote, int unitPrice) {
    return new CrupdateInvoice()
        .ref("BP001")
        .title("Avoir")
        .status(PROPOSAL)
        .creditNote(creditNote)
        .products(
            List.of(
                new CreateProduct()
                    .description("Produit")
                    .quantity(2)
                    .unitPrice(unitPrice)
                    .vatPercent(2000)));
  }

  @Test
  void credit_note_amounts_are_negative() {
    var domain = mapper.toDomain("user", "id", invoice(true, 10000));

    assertTrue(domain.isCreditNote());
    assertEquals(-20000, domain.getTotalPriceWithoutVat().getCentsRoundUp());
    assertEquals(-4000, domain.getTotalVat().getCentsRoundUp());
    assertEquals(-24000, domain.getTotalPriceWithVat().getCentsRoundUp());
  }

  @Test
  void credit_note_with_already_negative_price_is_not_negated_twice() {
    var domain = mapper.toDomain("user", "id", invoice(true, -10000));

    assertEquals(-24000, domain.getTotalPriceWithVat().getCentsRoundUp());
  }

  @Test
  void regular_invoice_amounts_stay_positive() {
    var domain = mapper.toDomain("user", "id", invoice(null, 10000));

    assertFalse(domain.isCreditNote());
    assertEquals(24000, domain.getTotalPriceWithVat().getCentsRoundUp());
  }
}
