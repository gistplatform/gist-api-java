package com.getgist.api;

/** Ecommerce namespace exposing its seven cached resources; not a resource itself. */
public final class Ecommerce {
  private final EcommerceStores stores;
  private final EcommerceCustomers customers;
  private final EcommerceOrders orders;
  private final EcommerceProducts products;
  private final EcommerceVariants variants;
  private final EcommerceCategories categories;
  private final EcommerceCarts carts;

  Ecommerce(Transport transport) {
    this.stores = new EcommerceStores(transport);
    this.customers = new EcommerceCustomers(transport);
    this.orders = new EcommerceOrders(transport);
    this.products = new EcommerceProducts(transport);
    this.variants = new EcommerceVariants(transport);
    this.categories = new EcommerceCategories(transport);
    this.carts = new EcommerceCarts(transport);
  }

  public EcommerceStores stores() {
    return stores;
  }

  public EcommerceCustomers customers() {
    return customers;
  }

  public EcommerceOrders orders() {
    return orders;
  }

  public EcommerceProducts products() {
    return products;
  }

  public EcommerceVariants variants() {
    return variants;
  }

  public EcommerceCategories categories() {
    return categories;
  }

  public EcommerceCarts carts() {
    return carts;
  }

  @Override
  public String toString() {
    return "#<Ecommerce>";
  }
}
