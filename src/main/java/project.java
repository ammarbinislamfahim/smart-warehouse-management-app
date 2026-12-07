import controller.ProductController;
import model.ProductModel;
import view.ProductView;

public class project {
    public static void main(String[] args) {
        new ProductController(new ProductModel(), new ProductView()).run();
    }
}
